package com.example.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.FactCheck
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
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
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.ChecklistItemStatus
import com.example.data.JobChecklistItem
import com.example.data.JobChecklistManager
import com.example.data.JobChecklistProgress
import com.example.ui.theme.MonoNumberSmall
import com.example.ui.theme.ProfitGreenContainer
import com.example.ui.theme.ProfitGreenDarkContainer
import com.example.ui.theme.ProfitGreenOnContainer
import com.example.ui.theme.ProfitGreenOnDarkContainer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Reusable compact completion progress strip (e.g., "4 of 6 Complete") displayed on Job Cards
 * in the Jobs Switcher and on Active Job summary banners.
 */
@Composable
fun JobChecklistProgressStrip(
    progress: JobChecklistProgress,
    testTagPrefix: String,
    modifier: Modifier = Modifier
) {
    val darkTheme = isSystemInDarkTheme()
    val completeBg = if (darkTheme) ProfitGreenDarkContainer else ProfitGreenContainer
    val completeFg = if (darkTheme) ProfitGreenOnDarkContainer else ProfitGreenOnContainer
    val accentColor = if (progress.isAllDone) completeFg else MaterialTheme.colorScheme.primary
    val trackColor = if (progress.isAllDone) {
        completeBg
    } else {
        MaterialTheme.colorScheme.surfaceContainerHighest
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("${testTagPrefix}_checklist_progress_strip"),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Icon(
                    imageVector = if (progress.isAllDone) Icons.Default.CheckCircle else Icons.AutoMirrored.Filled.FactCheck,
                    contentDescription = null,
                    tint = accentColor,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = stringResource(R.string.job_checklist_section_label),
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                text = progress.summaryLabel,
                style = MonoNumberSmall.copy(fontWeight = FontWeight.Bold),
                color = accentColor,
                modifier = Modifier.testTag("${testTagPrefix}_checklist_progress_label")
            )
        }
        LinearProgressIndicator(
            progress = { progress.progressFraction },
            color = accentColor,
            trackColor = trackColor,
            strokeCap = StrokeCap.Round,
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp))
                .testTag("${testTagPrefix}_checklist_progress_bar")
        )
    }
}

/**
 * Reusable "Job Milestones & Inspection Checklist" card embedded inside both the Estimate view
 * and the crew's Field Scope Summary. Pre-populates 6 standard residential milestones, supports
 * checking off steps, marking any step "N/A", adding/deleting custom items, and displays a live
 * completion progress bar + full team audit trail (who checked off each step and when).
 */
@Composable
fun JobMilestonesChecklistCard(
    estimateId: Long,
    items: List<JobChecklistItem>,
    onToggleCompleted: (itemId: String) -> Unit,
    onToggleNotApplicable: (itemId: String) -> Unit,
    onAddCustomItem: (title: String, note: String) -> Unit,
    onDeleteCustomItem: (itemId: String) -> Unit,
    isAdmin: Boolean = true,
    initiallyExpanded: Boolean = true,
    jobTitle: String? = null,
    testTagPrefix: String = "job",
    modifier: Modifier = Modifier
) {
    val progress = remember(items) { JobChecklistManager.computeProgress(items) }
    var expanded by remember(estimateId) { mutableStateOf(initiallyExpanded) }
    var showAddDialog by remember(estimateId) { mutableStateOf(false) }
    var pendingDeleteItem by remember(estimateId) { mutableStateOf<JobChecklistItem?>(null) }

    val darkTheme = isSystemInDarkTheme()
    val completeBg = if (darkTheme) ProfitGreenDarkContainer else ProfitGreenContainer
    val completeFg = if (darkTheme) ProfitGreenOnDarkContainer else ProfitGreenOnContainer

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            width = if (progress.isAllDone) 1.3.dp else 1.dp,
            color = if (progress.isAllDone) completeFg.copy(alpha = 0.45f) else MaterialTheme.colorScheme.outlineVariant
        ),
        shape = MaterialTheme.shapes.large,
        modifier = modifier
            .fillMaxWidth()
            .testTag("${testTagPrefix}_milestones_checklist_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Card Header (Tap to collapse/expand) + "+ Add Step" CTA
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { expanded = !expanded }
                    .padding(vertical = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = if (progress.isAllDone) Icons.Default.CheckCircle else Icons.AutoMirrored.Filled.FactCheck,
                        contentDescription = null,
                        tint = if (progress.isAllDone) completeFg else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Column {
                        Row(
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(R.string.job_checklist_card_title),
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            InfoTip(HelpTopics.JobChecklist)
                        }
                        if (!jobTitle.isNullOrBlank()) {
                            Text(
                                text = jobTitle,
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.testTag("${testTagPrefix}_checklist_job_title")
                            )
                        }
                        Text(
                            text = stringResource(R.string.job_checklist_subtitle),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Icon(
                    imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = if (expanded) "Collapse job checklist" else "Expand job checklist",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(22.dp)
                )
            }

            // Completion Progress Bar (Always visible even when collapsed)
            Surface(
                color = if (progress.isAllDone) {
                    completeBg.copy(alpha = 0.55f)
                } else {
                    MaterialTheme.colorScheme.surfaceContainerLow
                },
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    JobChecklistProgressStrip(
                        progress = progress,
                        testTagPrefix = testTagPrefix
                    )
                }
            }

            AnimatedVisibility(visible = expanded) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items.forEachIndexed { idx, item ->
                        JobChecklistRow(
                            item = item,
                            testTagPrefix = testTagPrefix,
                            onToggleCompleted = { onToggleCompleted(item.id) },
                            onToggleNotApplicable = { onToggleNotApplicable(item.id) },
                            onDeleteCustom = if (isAdmin && item.isCustom) {
                                { pendingDeleteItem = item }
                            } else null
                        )
                        if (idx < items.lastIndex) {
                            HorizontalDivider(
                                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)
                            )
                        }
                    }

                    Spacer(Modifier.height(2.dp))

                    // Add Custom Milestone CTA
                    FilledTonalButton(
                        onClick = { showAddDialog = true },
                        enabled = items.size < JobChecklistManager.MAX_CHECKLIST_ITEMS,
                        shape = MaterialTheme.shapes.medium,
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("${testTagPrefix}_checklist_add_custom_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.job_checklist_add_custom),
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
                        )
                    }
                }
            }
        }
    }

    if (showAddDialog) {
        AddCustomMilestoneDialog(
            existingTitles = items.map { it.title },
            onConfirm = { title, note ->
                onAddCustomItem(title, note)
                showAddDialog = false
            },
            onDismiss = { showAddDialog = false }
        )
    }

    if (isAdmin) {
        pendingDeleteItem?.let { item ->
            DeleteConfirmationDialog(
                entityLabel = "Checklist Milestone",
                itemName = item.title,
                consequenceDetail = "This removes the custom milestone from this job's inspection checklist.",
                testTagPrefix = "delete_milestone_${item.id}",
                onConfirm = {
                    onDeleteCustomItem(item.id)
                    pendingDeleteItem = null
                },
                onDismiss = { pendingDeleteItem = null }
            )
        }
    }
}

@Composable
private fun JobChecklistRow(
    item: JobChecklistItem,
    testTagPrefix: String,
    onToggleCompleted: () -> Unit,
    onToggleNotApplicable: () -> Unit,
    onDeleteCustom: (() -> Unit)?
) {
    val status = item.statusEnum()
    val isCompleted = status == ChecklistItemStatus.COMPLETED
    val isNa = status == ChecklistItemStatus.NOT_APPLICABLE
    val darkTheme = isSystemInDarkTheme()
    val completeBg = if (darkTheme) ProfitGreenDarkContainer else ProfitGreenContainer
    val completeFg = if (darkTheme) ProfitGreenOnDarkContainer else ProfitGreenOnContainer
    val auditTimestamp = remember(item.completedAtMs) {
        item.completedAtMs?.let { formatChecklistAuditTime(it) }.orEmpty()
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(
                when {
                    isCompleted -> completeBg.copy(alpha = 0.25f)
                    isNa -> MaterialTheme.colorScheme.surfaceContainerLow.copy(alpha = 0.65f)
                    else -> MaterialTheme.colorScheme.surface
                }
            )
            .clickable(onClick = onToggleCompleted)
            .padding(vertical = 6.dp, horizontal = 4.dp)
            .testTag("${testTagPrefix}_checklist_row_${item.id}"),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Checkbox(
            checked = isCompleted,
            onCheckedChange = { onToggleCompleted() },
            colors = CheckboxDefaults.colors(
                checkedColor = completeFg,
                checkmarkColor = MaterialTheme.colorScheme.surface
            ),
            modifier = Modifier
                .size(48.dp)
                .testTag("${testTagPrefix}_checklist_check_${item.id}")
        )

        Column(
            modifier = Modifier
                .weight(1f)
                .padding(top = 6.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontWeight = if (isCompleted || !isNa) FontWeight.SemiBold else FontWeight.Normal,
                        textDecoration = if (isNa) TextDecoration.LineThrough else TextDecoration.None
                    ),
                    color = when {
                        isNa -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f)
                        isCompleted -> MaterialTheme.colorScheme.onSurface
                        else -> MaterialTheme.colorScheme.onSurface
                    },
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (item.isCustom) {
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        shape = RoundedCornerShape(5.dp)
                    ) {
                        Text(
                            text = "Custom",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                        )
                    }
                }
            }

            if (item.note.isNotBlank()) {
                Text(
                    text = item.note,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            // Audit Trail Badge (who completed or marked N/A + date/time)
            if ((isCompleted || isNa) && (item.completedByName.isNotBlank() || auditTimestamp.isNotBlank())) {
                val actionVerb = if (isCompleted) "Completed by" else "Marked N/A by"
                val actor = item.completedByName.trim().ifBlank { "Team Member" }
                val auditLine = buildString {
                    append("$actionVerb $actor")
                    if (auditTimestamp.isNotBlank()) {
                        append(" • $auditTimestamp")
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.testTag("${testTagPrefix}_checklist_audit_${item.id}")
                ) {
                    Icon(
                        imageVector = if (isCompleted) Icons.Default.Person else Icons.Default.Block,
                        contentDescription = null,
                        tint = if (isCompleted) completeFg else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(12.dp)
                    )
                    Text(
                        text = auditLine,
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                        color = if (isCompleted) completeFg else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        // Right-side Controls: N/A pill + Delete (for custom items)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier.padding(top = 4.dp)
        ) {
            Surface(
                onClick = onToggleNotApplicable,
                color = if (isNa) {
                    MaterialTheme.colorScheme.secondaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceContainerLow
                },
                border = BorderStroke(
                    width = 1.dp,
                    color = if (isNa) {
                        MaterialTheme.colorScheme.secondary
                    } else {
                        MaterialTheme.colorScheme.outlineVariant
                    }
                ),
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier
                    .height(40.dp)
                    .testTag("${testTagPrefix}_checklist_na_${item.id}")
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.padding(horizontal = 10.dp)
                ) {
                    Text(
                        text = stringResource(R.string.job_checklist_mark_na),
                        style = MaterialTheme.typography.labelSmall.copy(
                            fontWeight = if (isNa) FontWeight.Bold else FontWeight.Medium
                        ),
                        color = if (isNa) {
                            MaterialTheme.colorScheme.onSecondaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
            }

            if (onDeleteCustom != null) {
                IconButton(
                    onClick = onDeleteCustom,
                    modifier = Modifier
                        .size(40.dp)
                        .testTag("${testTagPrefix}_checklist_delete_${item.id}")
                ) {
                    Icon(
                        imageVector = Icons.Default.DeleteOutline,
                        contentDescription = "Delete custom milestone",
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun AddCustomMilestoneDialog(
    existingTitles: List<String>,
    onConfirm: (title: String, note: String) -> Unit,
    onDismiss: () -> Unit
) {
    var titleText by remember { mutableStateOf("") }
    var noteText by remember { mutableStateOf("") }
    val existingLower = remember(existingTitles) {
        existingTitles.map { it.trim().lowercase(Locale.US) }.toSet()
    }
    val availableSuggestions = remember(existingLower) {
        JobChecklistManager.QUICK_CUSTOM_SUGGESTIONS.filterNot {
            it.trim().lowercase(Locale.US) in existingLower
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = stringResource(R.string.job_checklist_add_dialog_title),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (availableSuggestions.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "Quick-Add Common Milestones",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(availableSuggestions, key = { it }) { suggestion ->
                                SuggestionChip(
                                    onClick = { titleText = suggestion },
                                    label = { Text(suggestion, maxLines = 1) }
                                )
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = titleText,
                    onValueChange = { titleText = it },
                    label = { Text(stringResource(R.string.job_checklist_title_label)) },
                    placeholder = {
                        Text(
                            text = stringResource(R.string.job_checklist_title_placeholder),
                            style = MaterialTheme.typography.bodySmall
                        )
                    },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("checklist_custom_title_input")
                )

                OutlinedTextField(
                    value = noteText,
                    onValueChange = { noteText = it },
                    label = { Text(stringResource(R.string.job_checklist_note_label)) },
                    placeholder = {
                        Text(
                            text = stringResource(R.string.job_checklist_note_placeholder),
                            style = MaterialTheme.typography.bodySmall
                        )
                    },
                    minLines = 2,
                    maxLines = 3,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("checklist_custom_note_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(titleText.trim(), noteText.trim()) },
                enabled = titleText.trim().isNotEmpty(),
                modifier = Modifier.testTag("checklist_custom_save_button")
            ) {
                Text(stringResource(R.string.action_add))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}

private fun formatChecklistAuditTime(epochMs: Long): String {
    if (epochMs <= 0L) return ""
    return SimpleDateFormat("MMM d, yyyy • h:mm a", Locale.US).format(Date(epochMs))
}
