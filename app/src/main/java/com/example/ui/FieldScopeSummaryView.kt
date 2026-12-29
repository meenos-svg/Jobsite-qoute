package com.example.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Notes
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.AssignmentTurnedIn
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.Engineering
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.ChangeOrderEntity
import com.example.data.ChangeOrderItem
import com.example.data.ChangeOrderStatus
import com.example.data.EstimateEntity
import com.example.data.EstimateStatus
import com.example.data.GlobalSettings
import com.example.data.PriceBookIdNormalizer
import com.example.data.PriceBookItemEntity
import com.example.data.ProjectPhotoEntity
import com.example.data.ScopeStatus
import com.example.domain.CalculatedLineItem
import com.example.domain.ChangeOrderShoppingItem
import com.example.domain.EstimateCalculation
import com.example.domain.EstimateCalculator
import com.example.domain.JobChangeOrdersSummary
import com.example.domain.ProjectPhotoGalleryOrganizer
import com.example.ui.theme.MonoNumberMedium
import com.example.ui.theme.MonoNumberSmall
import com.example.ui.theme.ProfitGreenContainer
import com.example.ui.theme.ProfitGreenDarkContainer
import com.example.ui.theme.ProfitGreenOnContainer
import com.example.ui.theme.ProfitGreenOnDarkContainer
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Formats an estimate's "Last updated by [User Name] at [Time]" label for crew alignment.
 */
fun formatLastUpdatedAttribution(updatedByName: String, updatedAtMs: Long): String {
    val cleanName = updatedByName.trim()
    val timeLabel = formatFieldTimestamp(updatedAtMs)
    return when {
        cleanName.isNotEmpty() && timeLabel.isNotEmpty() -> "Last updated by $cleanName at $timeLabel"
        cleanName.isNotEmpty() -> "Last updated by $cleanName"
        timeLabel.isNotEmpty() -> "Last updated at $timeLabel"
        else -> "Synced with team workspace"
    }
}

fun formatFieldTimestamp(epochMs: Long): String {
    if (epochMs <= 0L) return ""
    val nowCal = Calendar.getInstance()
    val targetCal = Calendar.getInstance().apply { timeInMillis = epochMs }
    val sameDay = nowCal.get(Calendar.YEAR) == targetCal.get(Calendar.YEAR) &&
        nowCal.get(Calendar.DAY_OF_YEAR) == targetCal.get(Calendar.DAY_OF_YEAR)
    val pattern = if (sameDay) "h:mm a" else "MMM d, h:mm a"
    return SimpleDateFormat(pattern, Locale.US).format(Date(epochMs))
}

@Composable
private fun scopeStatusColorsAndIcon(status: ScopeStatus): Triple<Color, Color, ImageVector> {
    val darkTheme = isSystemInDarkTheme()
    return when (status) {
        ScopeStatus.FINALIZED -> Triple(
            if (darkTheme) ProfitGreenDarkContainer else ProfitGreenContainer,
            if (darkTheme) ProfitGreenOnDarkContainer else ProfitGreenOnContainer,
            Icons.Default.Verified
        )
        ScopeStatus.IN_PROGRESS -> Triple(
            MaterialTheme.colorScheme.primaryContainer,
            MaterialTheme.colorScheme.onPrimaryContainer,
            Icons.Default.Engineering
        )
        ScopeStatus.DRAFT -> Triple(
            MaterialTheme.colorScheme.secondaryContainer,
            MaterialTheme.colorScheme.onSecondaryContainer,
            Icons.Default.EditNote
        )
    }
}

/**
 * Compact read-only Scope Status pill (`Draft`, `In Progress`, `Finalized Scope`)
 * used in job switcher lists and summary headers.
 */
@Composable
fun ScopeStatusBadge(
    scopeStatus: ScopeStatus,
    modifier: Modifier = Modifier,
    showScopePrefix: Boolean = false
) {
    val (containerColor, contentColor, icon) = scopeStatusColorsAndIcon(scopeStatus)
    Surface(
        color = containerColor,
        shape = RoundedCornerShape(8.dp),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(13.dp)
            )
            Text(
                // Prefix distinguishes the scope badge from the quote-status chip shown beside it
                text = if (showScopePrefix) {
                    "Scope: " + when (scopeStatus) {
                        ScopeStatus.DRAFT -> "Draft"
                        ScopeStatus.IN_PROGRESS -> "In Progress"
                        ScopeStatus.FINALIZED -> "Finalized"
                    }
                } else {
                    scopeStatus.label
                },
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                color = contentColor,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

/**
 * Interactive dropdown chip allowing any team member to mark a job's Scope Status as
 * `Draft`, `In Progress`, or `Finalized Scope`, immediately syncing to all teammates' devices.
 */
@Composable
fun ScopeStatusDropdownChip(
    scopeStatus: ScopeStatus,
    onSelectScopeStatus: (ScopeStatus) -> Unit,
    testTag: String,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }
    val (containerColor, contentColor, icon) = scopeStatusColorsAndIcon(scopeStatus)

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
                modifier = Modifier.padding(start = 10.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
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
                    // "Scope:" prefix tells it apart from the quote-status chip shown beside it
                    text = "Scope: " + when (scopeStatus) {
                        ScopeStatus.DRAFT -> "Draft"
                        ScopeStatus.IN_PROGRESS -> "In Progress"
                        ScopeStatus.FINALIZED -> "Finalized"
                    },
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                    color = contentColor,
                    maxLines = 1,
                    softWrap = false
                )
                Icon(
                    imageVector = Icons.Default.ArrowDropDown,
                    contentDescription = "Change scope status",
                    tint = contentColor,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            ScopeStatus.entries.forEach { option ->
                val optIcon = when (option) {
                    ScopeStatus.DRAFT -> Icons.Default.EditNote
                    ScopeStatus.IN_PROGRESS -> Icons.Default.Engineering
                    ScopeStatus.FINALIZED -> Icons.Default.Verified
                }
                val optDesc = when (option) {
                    ScopeStatus.DRAFT -> "Still being estimated in office"
                    ScopeStatus.IN_PROGRESS -> "Active field execution underway"
                    ScopeStatus.FINALIZED -> "Locked scope approved for crew"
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
                        Column {
                            Text(
                                text = option.label,
                                fontWeight = if (option == scopeStatus) FontWeight.Bold else FontWeight.Normal
                            )
                            Text(
                                text = optDesc,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    },
                    onClick = {
                        expanded = false
                        if (option != scopeStatus) {
                            onSelectScopeStatus(option)
                        }
                    }
                )
            }
        }
    }
}

/**
 * Clean, read-only Field Scope Summary designed for field crews on site.
 * Displays the Scope Status, last updater attribution, approved line items, order quantities
 * (with waste factored in), material SKUs / Lowe's item numbers, estimated labor hours,
 * field verification callouts, and site notes — strictly without pricing or markup clutter.
 */
@Composable
fun FieldScopeSummaryView(
    estimate: EstimateEntity?,
    calculation: EstimateCalculation,
    priceBook: List<PriceBookItemEntity>,
    onUpdateScopeStatus: (ScopeStatus) -> Unit,
    onCopyMessage: (String) -> Unit,
    isAdmin: Boolean = false,
    isSyncedToCompanyJobs: Boolean = false,
    changeOrdersSummary: JobChangeOrdersSummary = JobChangeOrdersSummary(),
    photos: List<ProjectPhotoEntity> = emptyList(),
    onAddJobPhoto: (() -> Unit)? = null,
    onOpenPhoto: ((ProjectPhotoEntity) -> Unit)? = null,
    onToggleChecklistCompleted: ((estimateId: Long, itemId: String) -> Unit)? = null,
    onToggleChecklistNotApplicable: ((estimateId: Long, itemId: String) -> Unit)? = null,
    onAddCustomChecklistItem: ((estimateId: Long, title: String, note: String) -> Unit)? = null,
    onDeleteCustomChecklistItem: ((estimateId: Long, itemId: String) -> Unit)? = null,
    settings: GlobalSettings = GlobalSettings(),
    currentUserId: String = "",
    onCreateChangeOrder: ((title: String, reasonNote: String, items: List<ChangeOrderItem>, status: ChangeOrderStatus, photoIds: List<String>) -> Unit)? = null,
    onUpdateChangeOrder: ((co: ChangeOrderEntity, title: String, reasonNote: String, items: List<ChangeOrderItem>, status: ChangeOrderStatus, photoIds: List<String>) -> Unit)? = null,
    onToggleChangeOrderStatus: ((co: ChangeOrderEntity, newStatus: ChangeOrderStatus) -> Unit)? = null,
    onDeleteChangeOrder: ((co: ChangeOrderEntity) -> Unit)? = null,
    /** Saves corrected site notes. Null hides the Edit button (crew, or a closed-out job). */
    onEditSiteNotes: ((String) -> Unit)? = null,
    /** Saves a corrected scope narrative. Null hides the Edit button. */
    onEditScopeNarrative: ((String) -> Unit)? = null,
    crewCostPerHour: Double = 0.0,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scopeStatus = estimate?.scopeStatusEnum() ?: ScopeStatus.DRAFT
    val lockedSnapshot = remember(estimate?.approvedScopeJson) { estimate?.approvedScopeSnapshot() }
    val (bannerBg, bannerFg, bannerIcon) = scopeStatusColorsAndIcon(scopeStatus)
    val attributionText = remember(estimate?.lastUpdatedByName, estimate?.updatedAt) {
        formatLastUpdatedAttribution(
            updatedByName = estimate?.lastUpdatedByName.orEmpty(),
            updatedAtMs = estimate?.updatedAt ?: 0L
        )
    }
    val priceBookByItemId = remember(priceBook) {
        priceBook.associateBy { PriceBookIdNormalizer.normalize(it.lowes_item_number) }
    }
    val groupedLines = remember(calculation.lines) {
        calculation.lines.groupBy { it.item.category.ifBlank { "General" } }
    }
    val approvedCoItems = changeOrdersSummary.approvedShoppingItems
    val totalShoppingItemsCount = calculation.lines.size + approvedCoItems.size
    val totalLaborHoursWithCos = calculation.baseLaborHours + changeOrdersSummary.approvedLaborHoursDelta
    val verificationItems = remember(calculation.lines) {
        calculation.lines.filter { it.item.needsVerification }
    }
    val pulledItemStates = remember(estimate?.id) {
        mutableStateMapOf<String, Boolean>()
    }
    val pulledCount = calculation.lines.count { pulledItemStates["base_${it.item.id}"] == true } +
        approvedCoItems.count { pulledItemStates[it.key] == true }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("field_scope_summary_view"),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Scope Alignment Status & Attribution Banner
        Card(
            colors = CardDefaults.cardColors(containerColor = bannerBg),
            shape = MaterialTheme.shapes.large,
            modifier = Modifier.fillMaxWidth()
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
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = bannerIcon,
                            contentDescription = null,
                            tint = bannerFg,
                            modifier = Modifier.size(22.dp)
                        )
                        Column {
                            Row(
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = stringResource(R.string.field_scope_summary_title),
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                    color = bannerFg,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                InfoTip(HelpTopics.FieldScopeSummary)
                            }
                            Text(
                                text = when (scopeStatus) {
                                    ScopeStatus.FINALIZED -> "Approved for field execution — pull materials & build to spec"
                                    ScopeStatus.IN_PROGRESS -> "Job in progress — crew locked to quantities & site notes below"
                                    ScopeStatus.DRAFT -> "Draft scope — still being priced; confirm before pulling materials"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = bannerFg.copy(alpha = 0.88f)
                            )
                        }
                    }
                    Spacer(Modifier.width(8.dp))
                    ScopeStatusDropdownChip(
                        scopeStatus = scopeStatus,
                        onSelectScopeStatus = onUpdateScopeStatus,
                        testTag = "field_scope_status_dropdown"
                    )
                }

                Surface(
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Person,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = attributionText,
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.testTag("field_scope_attribution_badge")
                        )
                    }
                }
            }
        }

        // 1b. Locked Approved Scope Baseline Card (shown once Quote is marked Won / In Progress)
        if (lockedSnapshot != null) {
            LockedApprovedScopeCard(
                snapshot = lockedSnapshot,
                currentCalculation = calculation,
                isAdmin = isAdmin,
                isSyncedToCompanyJobs = isSyncedToCompanyJobs
            )
        }

        // 2. Read-Only Field Overview Strip (Zero Pricing / Zero Markup)
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            shape = MaterialTheme.shapes.large,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = estimate?.projectTitle?.trim()?.ifBlank { "Untitled Job" } ?: "Untitled Job",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        val clientAndAddress = listOfNotNull(
                            estimate?.clientName?.trim()?.ifBlank { null },
                            estimate?.jobAddress?.trim()?.ifBlank { null }
                        ).joinToString(" • ").ifBlank { "No client or job address entered" }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.LocationOn,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = clientAndAddress,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        val scheduledMs = estimate?.scheduledDateMs
                        if (scheduledMs != null) {
                            val formattedSchedule = remember(scheduledMs) {
                                SimpleDateFormat("EEE, MMM d, yyyy", Locale.US).apply {
                                    timeZone = TimeZone.getTimeZone("UTC")
                                }.format(Date(scheduledMs))
                            }
                            Surface(
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                                shape = RoundedCornerShape(6.dp),
                                modifier = Modifier.testTag("field_scope_schedule_badge")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.CalendarMonth,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.size(13.dp)
                                    )
                                    Text(
                                        text = "Scheduled: $formattedSchedule",
                                        style = MonoNumberSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                }
                            }
                        }
                    }

                    if (totalShoppingItemsCount > 0) {
                        Spacer(Modifier.width(8.dp))
                        FilledTonalButton(
                            onClick = {
                                val text = buildMaterialPullListText(
                                    estimate = estimate,
                                    groupedLines = groupedLines,
                                    approvedCoItems = approvedCoItems,
                                    priceBookByItemId = priceBookByItemId,
                                    totalLaborHours = totalLaborHoursWithCos
                                )
                                copyTextToClipboard(context, "Field Material Pull List", text)
                                onCopyMessage("Copied Field Scope & Material Pull List to clipboard.")
                            },
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("copy_field_pull_list_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.ContentCopy,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.field_scope_copy_pull_list))
                        }
                    }
                }

                // 3 Read-Only Crew Metrics (NO dollars, NO markups, NO margins)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FieldMetricBox(
                        icon = Icons.Default.Inventory2,
                        label = "Scope Items",
                        value = "$totalShoppingItemsCount",
                        modifier = Modifier.weight(1f)
                    )
                    FieldMetricBox(
                        icon = Icons.Default.Schedule,
                        label = "Est. Labor",
                        value = "${EstimateCalculator.formatDecimal(totalLaborHoursWithCos)} hrs",
                        modifier = Modifier.weight(1f)
                    )
                    FieldMetricBox(
                        icon = Icons.Default.WarningAmber,
                        label = "Site Checks",
                        value = "${verificationItems.size}",
                        highlightWarning = verificationItems.isNotEmpty(),
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        // 2b. Shared Crew Photo Gallery & Field Notes (Tap-to-Zoom Visual Context)
        if (onAddJobPhoto != null || photos.isNotEmpty()) {
            SharedCrewPhotoGalleryCard(
                title = stringResource(R.string.job_photos_crew_gallery_title),
                subtitle = stringResource(R.string.job_photos_crew_gallery_subtitle),
                photos = photos,
                onAddJobPhoto = { onAddJobPhoto?.invoke() },
                onOpenPhoto = { photo -> onOpenPhoto?.invoke(photo) },
                testTagPrefix = "field_scope"
            )
        }

        // 2c. Job Milestones & Inspection Checklist (Permits, Inspections & Closeout Sign-Offs)
        if (estimate != null && onToggleChecklistCompleted != null && onToggleChecklistNotApplicable != null) {
            val checklistItems = remember(estimate.checklistJson) { estimate.checklistItems() }
            JobMilestonesChecklistCard(
                estimateId = estimate.id,
                items = checklistItems,
                onToggleCompleted = { itemId -> onToggleChecklistCompleted(estimate.id, itemId) },
                onToggleNotApplicable = { itemId -> onToggleChecklistNotApplicable(estimate.id, itemId) },
                onAddCustomItem = { title, note ->
                    onAddCustomChecklistItem?.invoke(estimate.id, title, note)
                },
                onDeleteCustomItem = { itemId ->
                    onDeleteCustomChecklistItem?.invoke(estimate.id, itemId)
                },
                isAdmin = isAdmin,
                initiallyExpanded = estimate.estimateStatus().isApprovedOrWon,
                testTagPrefix = "field_scope"
            )
        }

        // 2d. Change Orders (Crew Request Submission & Admin Review/Execution on Active Jobs)
        if (estimate != null && onCreateChangeOrder != null && onUpdateChangeOrder != null &&
            onToggleChangeOrderStatus != null && onDeleteChangeOrder != null
        ) {
            val showFieldChangeOrders = estimate.estimateStatus().isActiveJob ||
                (estimate.estimateStatus() == EstimateStatus.COMPLETED && changeOrdersSummary.hasChangeOrders)
            if (showFieldChangeOrders) {
                ChangeOrdersCard(
                    estimateId = estimate.id,
                    summary = changeOrdersSummary,
                    settings = settings,
                    priceBook = priceBook,
                    isAdmin = isAdmin,
                    allowCreateAndEdit = estimate.estimateStatus().isActiveJob,
                    testTagPrefix = "field_scope",
                    crewCostPerHour = crewCostPerHour,
                    jobPhotos = photos,
                    currentUserId = currentUserId,
                    onOpenPhoto = { photo -> onOpenPhoto?.invoke(photo) },
                    onRequestAddJobPhoto = onAddJobPhoto,
                    onCreateChangeOrder = onCreateChangeOrder,
                    onUpdateChangeOrder = onUpdateChangeOrder,
                    onToggleStatus = onToggleChangeOrderStatus,
                    onDeleteChangeOrder = onDeleteChangeOrder
                )
            }
        }

        // 3. Field Verification Checklist (only when items are flagged)
        if (verificationItems.isNotEmpty()) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f)),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.35f)),
                shape = MaterialTheme.shapes.large,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.WarningAmber,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "${stringResource(R.string.field_scope_verification_title)} (${verificationItems.size})",
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onErrorContainer
                        )
                    }
                    verificationItems.forEach { calcLine ->
                        val note = calcLine.item.verificationNote.trim()
                            .ifBlank { "Confirm dimensions & site conditions before cutting or installing." }
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "• ${calcLine.item.itemName}",
                                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                            Text(
                                text = "  $note",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.85f)
                            )
                        }
                    }
                }
            }
        }

        // 4. Approved Material Pull List & Tasks Grouped by Category (Read-Only, No Markup/Pricing)
        if (totalShoppingItemsCount == 0) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                shape = MaterialTheme.shapes.large,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Checklist,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(28.dp)
                    )
                    Text(
                        text = stringResource(R.string.field_scope_empty_items),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.material_shopping_list_title),
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        InfoTip(HelpTopics.ShoppingList)
                    }
                    Text(
                        text = if (approvedCoItems.isNotEmpty()) {
                            "Crew pull checklist • Includes ${approvedCoItems.size} approved CO item(s) • No markup"
                        } else {
                            "Crew pull checklist • Read-only • No markup"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Surface(
                    color = if (pulledCount == totalShoppingItemsCount && totalShoppingItemsCount > 0) {
                        MaterialTheme.colorScheme.tertiaryContainer
                    } else {
                        MaterialTheme.colorScheme.secondaryContainer
                    },
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text(
                        text = "$pulledCount / $totalShoppingItemsCount pulled",
                        style = MonoNumberSmall.copy(fontWeight = FontWeight.Bold),
                        color = if (pulledCount == totalShoppingItemsCount && totalShoppingItemsCount > 0) {
                            MaterialTheme.colorScheme.onTertiaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSecondaryContainer
                        },
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            groupedLines.forEach { (category, itemsInCat) ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    shape = MaterialTheme.shapes.large,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = category,
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = "${itemsInCat.size} item(s)",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                        itemsInCat.forEachIndexed { idx, calcLine ->
                            val item = calcLine.item
                            val normalizedMatchedId = PriceBookIdNormalizer.normalize(item.matchedSkuCode.orEmpty())
                            val matchedPb = normalizedMatchedId.takeIf { it.isNotBlank() }?.let { priceBookByItemId[it] }
                            val resolvedItemId = matchedPb?.lowes_item_number ?: normalizedMatchedId
                            val orderQtyFormatted = EstimateCalculator.formatDecimal(calcLine.billedQty.toDouble())
                            val netQtyFormatted = EstimateCalculator.formatDecimal(item.qty)
                            val pullKey = "base_${item.id}"
                            val isPulled = pulledItemStates[pullKey] == true

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.Top
                            ) {
                                Checkbox(
                                    checked = isPulled,
                                    onCheckedChange = { checked ->
                                        pulledItemStates[pullKey] = checked
                                    },
                                    modifier = Modifier.testTag("shopping_list_check_${item.id}")
                                )
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Text(
                                        text = item.itemName,
                                        style = MaterialTheme.typography.bodyMedium.copy(
                                            fontWeight = FontWeight.SemiBold,
                                            textDecoration = if (isPulled) TextDecoration.LineThrough else TextDecoration.None
                                        ),
                                        color = if (isPulled) {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        } else {
                                            MaterialTheme.colorScheme.onSurface
                                        }
                                    )
                                    val badgeText = PriceBookIdNormalizer.displayBadge(resolvedItemId)
                                    if (badgeText.isNotBlank() || item.laborHours > 0.0) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            if (badgeText.isNotBlank()) {
                                                val isCustom = PriceBookIdNormalizer.isCustomId(resolvedItemId)
                                                Surface(
                                                    color = if (isCustom) {
                                                        MaterialTheme.colorScheme.secondaryContainer
                                                    } else {
                                                        MaterialTheme.colorScheme.tertiaryContainer
                                                    },
                                                    shape = RoundedCornerShape(6.dp),
                                                    modifier = Modifier.testTag("shopping_list_lowes_badge_${item.id}")
                                                ) {
                                                    Text(
                                                        text = badgeText,
                                                        style = MonoNumberSmall.copy(fontWeight = FontWeight.SemiBold),
                                                        color = if (isCustom) {
                                                            MaterialTheme.colorScheme.onSecondaryContainer
                                                        } else {
                                                            MaterialTheme.colorScheme.onTertiaryContainer
                                                        },
                                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                    )
                                                }
                                                CopyItemNumber(resolvedItemId)
                                            }
                                            if (item.laborHours > 0.0) {
                                                Text(
                                                    text = "${EstimateCalculator.formatDecimal(item.laborHours)} labor hrs",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                        }
                                    }
                                    if (item.wastePct > 0.0) {
                                        Text(
                                            text = "Net $netQtyFormatted ${item.unit} + ${EstimateCalculator.formatDecimal(item.wastePct)}% waste",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    if (item.needsVerification) {
                                        Text(
                                            text = "⚠ Verify on site" + if (item.verificationNote.isNotBlank()) ": ${item.verificationNote}" else "",
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                                            color = MaterialTheme.colorScheme.error
                                        )
                                    }
                                }

                                Spacer(Modifier.width(12.dp))

                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Column(
                                        horizontalAlignment = Alignment.End,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                    ) {
                                        Text(
                                            text = orderQtyFormatted,
                                            style = MonoNumberMedium.copy(fontWeight = FontWeight.Bold),
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            text = item.unit,
                                            style = MonoNumberSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }

                            val itemPhotos = remember(photos, item.id) {
                                ProjectPhotoGalleryOrganizer.photosForLineItem(photos, item.id)
                            }
                            if (itemPhotos.isNotEmpty()) {
                                LineItemPhotoAttachmentRow(
                                    lineItemId = item.id,
                                    photos = itemPhotos,
                                    onOpenPhoto = { photo -> onOpenPhoto?.invoke(photo) },
                                    onAddPhoto = null,
                                    modifier = Modifier.padding(start = 44.dp)
                                )
                            }

                            if (idx < itemsInCat.lastIndex) {
                                HorizontalDivider(
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                                )
                            }
                        }
                    }
                }
            }

            // Approved Change Order Materials Section (Read-Only, Zero Pricing/Markup Clutter)
            if (approvedCoItems.isNotEmpty()) {
                val darkTheme = isSystemInDarkTheme()
                val coBadgeBg = if (darkTheme) ProfitGreenDarkContainer else ProfitGreenContainer
                val coBadgeFg = if (darkTheme) ProfitGreenOnDarkContainer else ProfitGreenOnContainer

                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, coBadgeFg.copy(alpha = 0.35f)),
                    shape = MaterialTheme.shapes.large,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("shopping_list_change_orders_card")
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Approved Change Order Materials",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = coBadgeFg
                            )
                            Text(
                                text = "${approvedCoItems.size} item(s)",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                        approvedCoItems.forEachIndexed { idx, coItem ->
                            val isPulled = pulledItemStates[coItem.key] == true
                            val orderQtyFormatted = EstimateCalculator.formatDecimal(coItem.billedQty.toDouble())
                            val netQtyFormatted = EstimateCalculator.formatDecimal(coItem.item.qty)

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.Top
                            ) {
                                Checkbox(
                                    checked = isPulled,
                                    onCheckedChange = { checked ->
                                        pulledItemStates[coItem.key] = checked
                                    },
                                    modifier = Modifier.testTag("shopping_list_check_${coItem.key}")
                                )
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Surface(
                                            color = coBadgeBg,
                                            shape = RoundedCornerShape(5.dp)
                                        ) {
                                            Text(
                                                text = coItem.coNumber,
                                                style = MonoNumberSmall.copy(fontWeight = FontWeight.Bold),
                                                color = coBadgeFg,
                                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                            )
                                        }
                                        Text(
                                            text = coItem.item.itemName,
                                            style = MaterialTheme.typography.bodyMedium.copy(
                                                fontWeight = FontWeight.SemiBold,
                                                textDecoration = if (isPulled) TextDecoration.LineThrough else TextDecoration.None
                                            ),
                                            color = if (isPulled) {
                                                MaterialTheme.colorScheme.onSurfaceVariant
                                            } else {
                                                MaterialTheme.colorScheme.onSurface
                                            },
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                    val coItemId = PriceBookIdNormalizer.normalize(
                                        coItem.resolvedLowesItemNumber.ifBlank { coItem.item.matchedSkuCode.orEmpty() }
                                    )
                                    val coBadgeText = PriceBookIdNormalizer.displayBadge(coItemId)
                                    val metaParts = buildList {
                                        add(coItem.item.category)
                                        if (coItem.item.laborHours > 0.0) {
                                            add("${EstimateCalculator.formatDecimal(coItem.item.laborHours)} labor hrs")
                                        }
                                    }
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        if (coBadgeText.isNotBlank()) {
                                            val isCustom = PriceBookIdNormalizer.isCustomId(coItemId)
                                            Surface(
                                                color = if (isCustom) {
                                                    MaterialTheme.colorScheme.secondaryContainer
                                                } else {
                                                    MaterialTheme.colorScheme.tertiaryContainer
                                                },
                                                shape = RoundedCornerShape(6.dp)
                                            ) {
                                                Text(
                                                    text = coBadgeText,
                                                    style = MonoNumberSmall.copy(fontWeight = FontWeight.SemiBold),
                                                    color = if (isCustom) {
                                                        MaterialTheme.colorScheme.onSecondaryContainer
                                                    } else {
                                                        MaterialTheme.colorScheme.onTertiaryContainer
                                                    },
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                )
                                            }
                                            CopyItemNumber(coItemId)
                                        }
                                        Text(
                                            text = metaParts.joinToString(" • "),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    if (coItem.item.wastePct > 0.0) {
                                        Text(
                                            text = "Net $netQtyFormatted ${coItem.item.unit} + ${EstimateCalculator.formatDecimal(coItem.item.wastePct)}% waste",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                                Spacer(Modifier.width(12.dp))
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Column(
                                        horizontalAlignment = Alignment.End,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                    ) {
                                        Text(
                                            text = orderQtyFormatted,
                                            style = MonoNumberMedium.copy(fontWeight = FontWeight.Bold),
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            text = coItem.item.unit,
                                            style = MonoNumberSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                            if (idx < approvedCoItems.lastIndex) {
                                HorizontalDivider(
                                    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                                )
                            }
                        }
                    }
                }
            }
        }

        // 5. Site Notes & Phased Scope Instructions (admins can correct the wording)
        var editingSiteNotes by remember(estimate?.id) { mutableStateOf(false) }
        var editingNarrative by remember(estimate?.id) { mutableStateOf(false) }
        val cleanNotes = estimate?.scopeNotes?.trim().orEmpty()
        val cleanNarrative = com.example.domain.ScopeFreshness.strip(estimate?.proposalScopeNarrative.orEmpty()).trim()
        if (cleanNotes.isNotEmpty() || cleanNarrative.isNotEmpty()) {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                shape = MaterialTheme.shapes.large,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.AssignmentTurnedIn,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(R.string.field_scope_site_notes_title),
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            InfoTip(HelpTopics.SiteNotes)
                        }
                    }
                    if (cleanNotes.isNotEmpty()) {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.Notes,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text(
                                        text = "Field Site Notes",
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (onEditSiteNotes != null) {
                                        ScopeTextEditButton(
                                            testTag = "edit_site_notes_button",
                                            onClick = { editingSiteNotes = true }
                                        )
                                    }
                                }
                                Text(
                                    text = cleanNotes,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                    if (cleanNarrative.isNotEmpty()) {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = "Approved Scope Narrative",
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.weight(1f)
                                    )
                                    if (onEditScopeNarrative != null) {
                                        ScopeTextEditButton(
                                            testTag = "edit_scope_narrative_button",
                                            onClick = { editingNarrative = true }
                                        )
                                    }
                                }
                                Text(
                                    text = cleanNarrative,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }
            }
        }

        if (editingSiteNotes && onEditSiteNotes != null) {
            ScopeTextEditDialog(
                title = "Edit Field Site Notes",
                fieldLabel = "Field Site Notes",
                initialText = estimate?.scopeNotes.orEmpty(),
                testTagPrefix = "edit_site_notes",
                onDismiss = { editingSiteNotes = false },
                onSave = { updated ->
                    onEditSiteNotes(updated)
                    editingSiteNotes = false
                }
            )
        }
        if (editingNarrative && onEditScopeNarrative != null) {
            ScopeTextEditDialog(
                title = "Edit Scope Narrative",
                fieldLabel = "Scope Narrative",
                initialText = com.example.domain.ScopeFreshness.strip(estimate?.proposalScopeNarrative.orEmpty()),
                testTagPrefix = "edit_scope_narrative",
                onDismiss = { editingNarrative = false },
                onSave = { updated ->
                    onEditScopeNarrative(updated)
                    editingNarrative = false
                }
            )
        }
    }
}

@Composable
private fun ScopeTextEditButton(testTag: String, onClick: () -> Unit) {
    TextButton(
        onClick = onClick,
        modifier = Modifier.testTag(testTag)
    ) {
        Icon(
            imageVector = Icons.Default.Edit,
            contentDescription = null,
            modifier = Modifier.size(16.dp)
        )
        Spacer(Modifier.width(4.dp))
        Text("Edit")
    }
}

/**
 * Lets an admin fix wording the AI or a teammate got wrong. The draft is kept for as long as the
 * dialog is open, so a background sync of the estimate doesn't wipe what's being typed.
 */
@Composable
private fun ScopeTextEditDialog(
    title: String,
    fieldLabel: String,
    initialText: String,
    testTagPrefix: String,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit
) {
    var draftText by remember { mutableStateOf(initialText) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = draftText,
                onValueChange = { draftText = it },
                label = { Text(fieldLabel) },
                minLines = 10,
                maxLines = 18,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("${testTagPrefix}_text_field")
            )
        },
        confirmButton = {
            Button(
                onClick = { onSave(draftText.trim()) },
                modifier = Modifier.testTag("${testTagPrefix}_save_button")
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@Composable
private fun FieldMetricBox(
    icon: ImageVector,
    label: String,
    value: String,
    highlightWarning: Boolean = false,
    modifier: Modifier = Modifier
) {
    val bg = if (highlightWarning) {
        MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.6f)
    } else {
        MaterialTheme.colorScheme.surfaceContainerLow
    }
    val fg = if (highlightWarning) {
        MaterialTheme.colorScheme.onErrorContainer
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    Surface(
        color = bg,
        shape = MaterialTheme.shapes.medium,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (highlightWarning) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (highlightWarning) fg else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = value,
                style = MonoNumberMedium.copy(fontWeight = FontWeight.Bold),
                color = fg,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private fun buildMaterialPullListText(
    estimate: EstimateEntity?,
    groupedLines: Map<String, List<CalculatedLineItem>>,
    approvedCoItems: List<ChangeOrderShoppingItem>,
    priceBookByItemId: Map<String, PriceBookItemEntity>,
    totalLaborHours: Double
): String = buildString {
    val title = estimate?.projectTitle?.trim()?.ifBlank { "JobSite Field Scope" } ?: "JobSite Field Scope"
    val statusLabel = estimate?.scopeStatusEnum()?.label ?: ScopeStatus.DRAFT.label
    appendLine("FIELD SCOPE & MATERIAL PULL LIST")
    appendLine("Job: $title ($statusLabel)")
    estimate?.clientName?.trim()?.takeIf { it.isNotEmpty() }?.let { appendLine("Client: $it") }
    estimate?.jobAddress?.trim()?.takeIf { it.isNotEmpty() }?.let { appendLine("Address: $it") }
    appendLine(formatLastUpdatedAttribution(estimate?.lastUpdatedByName.orEmpty(), estimate?.updatedAt ?: 0L))
    appendLine("Estimated Labor: ${EstimateCalculator.formatDecimal(totalLaborHours)} hrs")
    appendLine()

    groupedLines.forEach { (category, lines) ->
        appendLine("[$category]")
        lines.forEach { calcLine ->
            val item = calcLine.item
            val orderQty = EstimateCalculator.formatDecimal(calcLine.billedQty.toDouble())
            val normalizedId = PriceBookIdNormalizer.normalize(item.matchedSkuCode.orEmpty())
            val pb = normalizedId.takeIf { it.isNotBlank() }?.let { priceBookByItemId[it] }
            val resolvedId = pb?.lowes_item_number ?: normalizedId
            val badgeSuffix = PriceBookIdNormalizer.displayBadge(resolvedId)
                .takeIf { it.isNotBlank() }
                ?.let { " | $it" }
                .orEmpty()
            appendLine("- [ ] $orderQty ${item.unit} — ${item.itemName}$badgeSuffix")
            if (item.needsVerification) {
                val note = item.verificationNote.trim().ifBlank { "Verify on site" }
                appendLine("      * VERIFY: $note")
            }
        }
        appendLine()
    }

    if (approvedCoItems.isNotEmpty()) {
        appendLine("[APPROVED CHANGE ORDERS]")
        approvedCoItems.forEach { coItem ->
            val item = coItem.item
            val orderQty = EstimateCalculator.formatDecimal(coItem.billedQty.toDouble())
            val resolvedId = PriceBookIdNormalizer.normalize(
                coItem.resolvedLowesItemNumber.ifBlank { item.matchedSkuCode.orEmpty() }
            )
            val badgeSuffix = PriceBookIdNormalizer.displayBadge(resolvedId)
                .takeIf { it.isNotBlank() }
                ?.let { " | $it" }
                .orEmpty()
            appendLine("- [ ] [${coItem.coNumber}] $orderQty ${item.unit} — ${item.itemName}$badgeSuffix")
        }
        appendLine()
    }

    val notes = estimate?.scopeNotes?.trim().orEmpty()
    if (notes.isNotEmpty()) {
        appendLine("SITE NOTES:")
        appendLine(notes)
    }
}.trim()

private fun copyTextToClipboard(context: Context, label: String, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
}
