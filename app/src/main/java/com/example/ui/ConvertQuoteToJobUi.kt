package com.example.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.Engineering
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.ApprovedScopeSnapshot
import com.example.data.EstimateEntity
import com.example.data.EstimateStatus
import com.example.data.PriceBookIdNormalizer
import com.example.domain.EstimateCalculation
import com.example.domain.EstimateCalculator
import com.example.ui.theme.MonoNumberMedium
import com.example.ui.theme.MonoNumberSmall
import com.example.ui.theme.ProfitGreenContainer
import com.example.ui.theme.ProfitGreenDarkContainer
import com.example.ui.theme.ProfitGreenOnContainer
import com.example.ui.theme.ProfitGreenOnDarkContainer
import java.math.BigDecimal

/**
 * Prominent lifecycle workflow card displayed on both the Estimate and Proposal views.
 * - For `Draft` / `Proposal Sent`: provides the primary **"Mark Quote Won -> Start Job"** CTA
 *   (plus a quick "Mark Proposal Sent" action when in Draft).
 * - For `Won / In Progress`: confirms the locked `approved_scope` snapshot & live team sync,
 *   with 1-tap actions to open the Field Scope & Material Shopping List or mark the job Completed.
 * - For `Completed`: displays a concise preserved-baseline completion strip.
 */
@Composable
fun ConvertQuoteToJobBannerCard(
    estimate: EstimateEntity,
    calculation: EstimateCalculation,
    isAdmin: Boolean,
    isSyncedToCompanyJobs: Boolean,
    testTagPrefix: String,
    onConvertQuoteToActiveJob: () -> Unit,
    onMarkProposalSent: () -> Unit,
    onMarkCompleted: () -> Unit,
    onOpenFieldScope: () -> Unit,
    modifier: Modifier = Modifier
) {
    val status = estimate.estimateStatus()
    val lockedSnapshot = remember(estimate.approvedScopeJson) { estimate.approvedScopeSnapshot() }
    val darkTheme = isSystemInDarkTheme()
    var showConfirmDialog by remember { mutableStateOf(false) }

    when {
        status.isOpenQuote -> {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                ),
                border = BorderStroke(1.2.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
                shape = MaterialTheme.shapes.large,
                modifier = modifier
                    .fillMaxWidth()
                    .testTag("${testTagPrefix}_convert_quote_card")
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
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = if (status == EstimateStatus.PROPOSAL_SENT) {
                                    Icons.AutoMirrored.Filled.Send
                                } else {
                                    Icons.Default.EditNote
                                },
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                            Column {
                                Text(
                                    text = if (status == EstimateStatus.PROPOSAL_SENT) {
                                        "Proposal Sent • Ready to Start?"
                                    } else {
                                        "Draft Quote • Ready to Win?"
                                    },
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "Locks approved scope baseline & pushes Material Shopping List to crew",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    Button(
                        onClick = { showConfirmDialog = true },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("${testTagPrefix}_mark_quote_won_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(R.string.convert_quote_cta),
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            InfoTip(HelpTopics.ConvertQuoteToJob)
                        }
                    }

                    if (status == EstimateStatus.DRAFT) {
                        OutlinedButton(
                            onClick = onMarkProposalSent,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("${testTagPrefix}_mark_proposal_sent_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Send,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.convert_quote_mark_sent))
                        }
                    }
                }
            }
        }

        status == EstimateStatus.WON_IN_PROGRESS -> {
            val greenBg = if (darkTheme) ProfitGreenDarkContainer else ProfitGreenContainer
            val greenFg = if (darkTheme) ProfitGreenOnDarkContainer else ProfitGreenOnContainer
            val lockedAtLabel = remember(estimate.approvedAtMs, lockedSnapshot?.lockedAtMs) {
                val ts = estimate.approvedAtMs ?: lockedSnapshot?.lockedAtMs ?: 0L
                formatFieldTimestamp(ts)
            }

            Card(
                colors = CardDefaults.cardColors(containerColor = greenBg),
                border = BorderStroke(1.dp, greenFg.copy(alpha = 0.28f)),
                shape = MaterialTheme.shapes.large,
                modifier = modifier
                    .fillMaxWidth()
                    .testTag("${testTagPrefix}_active_job_banner")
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
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Engineering,
                                contentDescription = null,
                                tint = greenFg,
                                modifier = Modifier.size(22.dp)
                            )
                            Column {
                                Text(
                                    text = "Won / In Progress • Active Field Job",
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                    color = greenFg
                                )
                                val subtitle = buildString {
                                    append("Approved scope locked")
                                    if (lockedAtLabel.isNotBlank()) append(" ($lockedAtLabel)")
                                    if (isSyncedToCompanyJobs) append(" • Synced to team jobs")
                                }
                                Text(
                                    text = subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = greenFg.copy(alpha = 0.88f)
                                )
                            }
                        }
                        if (isSyncedToCompanyJobs) {
                            Icon(
                                imageVector = Icons.Default.CloudDone,
                                contentDescription = "Synced to company jobs",
                                tint = greenFg,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    val checklistProgress = remember(estimate.checklistJson) {
                        estimate.checklistProgress()
                    }
                    Surface(
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.72f),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        JobChecklistProgressStrip(
                            progress = checklistProgress,
                            testTagPrefix = "${testTagPrefix}_active_job",
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilledTonalButton(
                            onClick = onOpenFieldScope,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("${testTagPrefix}_open_field_scope_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.Inventory2,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.convert_quote_view_field_scope),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        OutlinedButton(
                            onClick = onMarkCompleted,
                            border = BorderStroke(1.dp, greenFg.copy(alpha = 0.45f)),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("${testTagPrefix}_mark_completed_button")
                        ) {
                            Icon(
                                imageVector = Icons.Default.DoneAll,
                                contentDescription = null,
                                tint = greenFg,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.convert_quote_mark_completed),
                                color = greenFg,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        status == EstimateStatus.COMPLETED -> {
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
                shape = MaterialTheme.shapes.large,
                modifier = modifier
                    .fillMaxWidth()
                    .testTag("${testTagPrefix}_completed_job_banner")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Default.DoneAll,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.size(20.dp)
                        )
                        Column {
                            Text(
                                text = "Job Completed",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onTertiaryContainer
                            )
                            Text(
                                text = if (lockedSnapshot != null) {
                                    "Original approved scope baseline (${lockedSnapshot.items.size} items) preserved"
                                } else {
                                    "All field work marked complete"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.86f)
                            )
                        }
                    }
                    TextButton(
                        onClick = onOpenFieldScope,
                        modifier = Modifier.testTag("${testTagPrefix}_completed_view_scope_button")
                    ) {
                        Text("Scope")
                        Spacer(Modifier.width(4.dp))
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }
            }
        }
    }

    if (showConfirmDialog) {
        ConvertQuoteConfirmationDialog(
            estimate = estimate,
            calculation = calculation,
            isAdmin = isAdmin,
            onConfirm = {
                showConfirmDialog = false
                onConvertQuoteToActiveJob()
            },
            onDismiss = { showConfirmDialog = false }
        )
    }
}

@Composable
private fun ConvertQuoteConfirmationDialog(
    estimate: EstimateEntity,
    calculation: EstimateCalculation,
    isAdmin: Boolean,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val title = estimate.projectTitle.trim().ifBlank { "Untitled Job" }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Default.Lock,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        },
        title = {
            Text(
                text = stringResource(R.string.convert_quote_dialog_title),
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Converting \"$title\" to Won / In Progress will lock an immutable snapshot of the original approved scope and pin this job to the top of your company's active jobs list.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = MaterialTheme.shapes.medium,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "Baseline Snapshot to Lock",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.primary
                        )
                        BaselineSummaryRow(
                            label = "Original Line Items",
                            value = "${calculation.lines.size} item(s)"
                        )
                        BaselineSummaryRow(
                            label = "Quoted Labor Hours",
                            value = "${EstimateCalculator.formatDecimal(calculation.totalLaborHours)} hrs"
                        )
                        if (isAdmin) {
                            BaselineSummaryRow(
                                label = "Quoted Material Cost",
                                value = EstimateCalculator.formatCurrency(calculation.materialSubtotal)
                            )
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        BaselineSummaryRow(
                            label = "Quoted Total",
                            value = EstimateCalculator.formatCurrency(calculation.grandTotal),
                            emphasize = true
                        )
                    }
                }

                Text(
                    text = "Linked crew members will immediately see the active Field Scope and Material Shopping List.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                modifier = Modifier.testTag("confirm_convert_quote_to_job_button")
            ) {
                Icon(
                    imageVector = Icons.Default.CheckCircle,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.convert_quote_dialog_confirm))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}

/**
 * Displays the locked `approved_scope` baseline inside the Field Scope Summary so crew members
 * and admins never lose sight of the originally quoted items, quantities, labor hours, and
 * (for admins) quoted material cost & total.
 */
@Composable
fun LockedApprovedScopeCard(
    snapshot: ApprovedScopeSnapshot,
    currentCalculation: EstimateCalculation,
    isAdmin: Boolean,
    isSyncedToCompanyJobs: Boolean,
    modifier: Modifier = Modifier
) {
    val darkTheme = isSystemInDarkTheme()
    val greenBg = if (darkTheme) ProfitGreenDarkContainer else ProfitGreenContainer
    val greenFg = if (darkTheme) ProfitGreenOnDarkContainer else ProfitGreenOnContainer
    var itemsExpanded by remember { mutableStateOf(false) }

    val lockedTimeStr = remember(snapshot.lockedAtMs) { formatFieldTimestamp(snapshot.lockedAtMs) }
    val itemCountDelta = currentCalculation.lines.size - snapshot.items.size
    val laborDelta = currentCalculation.totalLaborHours - snapshot.quotedLaborHours
    val hasScopeChanged = itemCountDelta != 0 || kotlin.math.abs(laborDelta) >= 0.05

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.2.dp, greenFg.copy(alpha = 0.35f)),
        shape = MaterialTheme.shapes.large,
        modifier = modifier
            .fillMaxWidth()
            .testTag("locked_approved_scope_card")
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
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Surface(
                        color = greenBg,
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Lock,
                            contentDescription = "Locked scope baseline",
                            tint = greenFg,
                            modifier = Modifier
                                .padding(6.dp)
                                .size(16.dp)
                        )
                    }
                    Column {
                        Row(
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(R.string.locked_scope_title),
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            InfoTip(HelpTopics.LockedScope)
                        }
                        val lockerInfo = buildString {
                            if (snapshot.lockedByName.isNotBlank()) {
                                append("Locked by ${snapshot.lockedByName}")
                            } else {
                                append("Original bid baseline locked")
                            }
                            if (lockedTimeStr.isNotBlank()) {
                                append(" • $lockedTimeStr")
                            }
                        }
                        Text(
                            text = lockerInfo,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                if (isSyncedToCompanyJobs) {
                    Surface(
                        color = greenBg,
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.CloudDone,
                                contentDescription = null,
                                tint = greenFg,
                                modifier = Modifier.size(12.dp)
                            )
                            Text(
                                text = "Live Sync",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = greenFg
                            )
                        }
                    }
                }
            }

            // Role-aware baseline metrics (Crew members see strictly zero pricing/markup clutter)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                LockedMetricPill(
                    icon = Icons.Default.Inventory2,
                    label = "Locked Items",
                    value = "${snapshot.items.size}",
                    modifier = Modifier.weight(1f)
                )
                LockedMetricPill(
                    icon = Icons.Default.Schedule,
                    label = "Quoted Labor",
                    value = "${EstimateCalculator.formatDecimal(snapshot.quotedLaborHours)} hrs",
                    modifier = Modifier.weight(1f)
                )
            }

            if (isAdmin) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    LockedMetricPill(
                        icon = Icons.Default.Lock,
                        label = "Quoted Materials",
                        value = EstimateCalculator.formatCurrency(BigDecimal.valueOf(snapshot.quotedMaterialCost)),
                        modifier = Modifier.weight(1f)
                    )
                    LockedMetricPill(
                        icon = Icons.Default.CheckCircle,
                        label = "Quoted Total",
                        value = EstimateCalculator.formatCurrency(BigDecimal.valueOf(snapshot.quotedTotal)),
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            Surface(
                color = if (hasScopeChanged) {
                    MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f)
                } else {
                    greenBg.copy(alpha = 0.65f)
                },
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                val deltaText = if (!hasScopeChanged) {
                    "Current field scope matches the original approved baseline."
                } else {
                    val parts = buildList {
                        if (itemCountDelta != 0) {
                            val sign = if (itemCountDelta > 0) "+" else ""
                            add("$sign$itemCountDelta item(s)")
                        }
                        if (kotlin.math.abs(laborDelta) >= 0.05) {
                            val sign = if (laborDelta > 0) "+" else ""
                            add("$sign${EstimateCalculator.formatDecimal(laborDelta)} labor hrs")
                        }
                    }
                    "Active scope differs from locked baseline (${parts.joinToString(", ")}) — original bid preserved below."
                }
                Text(
                    text = deltaText,
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                    color = if (hasScopeChanged) MaterialTheme.colorScheme.onSecondaryContainer else greenFg,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                )
            }

            if (snapshot.items.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { itemsExpanded = !itemsExpanded }
                        .padding(vertical = 4.dp)
                        .testTag("toggle_locked_baseline_items"),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (itemsExpanded) {
                            "Hide Original Locked Scope Items"
                        } else {
                            "View Original Locked Scope Items (${snapshot.items.size})"
                        },
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.primary
                    )
                    Icon(
                        imageVector = if (itemsExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                }

                AnimatedVisibility(visible = itemsExpanded) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        snapshot.items.forEach { item ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = item.itemName,
                                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    val sub = buildList {
                                        add(item.category)
                                        if (item.laborHours > 0.0) {
                                            add("${EstimateCalculator.formatDecimal(item.laborHours)} hrs")
                                        }
                                        if (item.lowesItemNumber.isNotBlank()) {
                                            add(PriceBookIdNormalizer.displayBadge(item.lowesItemNumber))
                                        }
                                    }.joinToString(" • ")
                                    Text(
                                        text = sub,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = "${EstimateCalculator.formatDecimal(item.billedQty)} ${item.unit}",
                                    style = MonoNumberSmall.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onSurface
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
private fun BaselineSummaryRow(
    label: String,
    value: String,
    emphasize: Boolean = false
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = if (emphasize) {
                MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold)
            } else {
                MaterialTheme.typography.bodySmall
            },
            color = if (emphasize) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = if (emphasize) {
                MonoNumberMedium.copy(fontWeight = FontWeight.Bold)
            } else {
                MonoNumberSmall.copy(fontWeight = FontWeight.SemiBold)
            },
            color = if (emphasize) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun LockedMetricPill(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = MaterialTheme.shapes.medium,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(13.dp)
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = value,
                style = MonoNumberMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
