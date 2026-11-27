package com.example.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.PostAdd
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.EstimateTemplateEntity
import com.example.data.StarterEstimateTemplates
import com.example.domain.EstimateCalculator
import com.example.domain.EstimateTemplateSummary
import com.example.domain.TemplateApplyMode
import com.example.ui.theme.MonoNumberMedium
import com.example.ui.theme.MonoNumberSmall

/**
 * Compact Estimate Templates carousel card shown on the New Estimate tab for 1-tap population
 * of common project structures or saving the active estimate as a reusable template.
 */
@Composable
fun EstimateTemplatesStripCard(
    templates: List<EstimateTemplateSummary>,
    canSaveCurrentEstimate: Boolean,
    onQuickApplyTemplate: (EstimateTemplateSummary) -> Unit,
    onOpenLibrary: () -> Unit,
    onSaveCurrentAsTemplate: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shape = MaterialTheme.shapes.large,
        modifier = modifier
            .fillMaxWidth()
            .testTag("estimate_templates_card")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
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
                        imageVector = Icons.Default.Layers,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Column {
                        Row(
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${stringResource(R.string.templates_title)} (${templates.size})",
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            InfoTip(HelpTopics.Templates)
                        }
                        Text(
                            text = stringResource(R.string.templates_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                TextButton(
                    onClick = onOpenLibrary,
                    modifier = Modifier.testTag("templates_browse_all_button")
                ) {
                    Text(stringResource(R.string.templates_browse_all))
                }
            }

            if (templates.isNotEmpty()) {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(templates.take(6), key = { it.template.id }) { summary ->
                        QuickTemplateChipCard(
                            summary = summary,
                            onApply = { onQuickApplyTemplate(summary) }
                        )
                    }
                }
            } else {
                Text(
                    text = "No saved templates yet. Build an estimate below and tap Save as Template to reuse it anytime.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilledTonalButton(
                    onClick = onOpenLibrary,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("templates_open_library_button")
                ) {
                    Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Templates", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                OutlinedButton(
                    onClick = onSaveCurrentAsTemplate,
                    enabled = canSaveCurrentEstimate,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier
                        .weight(1.25f)
                        .height(48.dp)
                        .testTag("save_current_as_template_button")
                ) {
                    Icon(Icons.Default.BookmarkAdd, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.templates_save_current),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun QuickTemplateChipCard(
    summary: EstimateTemplateSummary,
    onApply: () -> Unit
) {
    Surface(
        onClick = onApply,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier
            .width(210.dp)
            .testTag("quick_template_card_${summary.template.id}")
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                StatusChip(
                    text = summary.template.category,
                    container = MaterialTheme.colorScheme.secondaryContainer,
                    content = MaterialTheme.colorScheme.onSecondaryContainer
                )
                Text(
                    text = "${summary.itemCount} items",
                    style = MonoNumberSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Text(
                text = summary.template.name,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = EstimateCalculator.formatCurrency(summary.estimatedGrandTotal),
                    style = MonoNumberMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = "Apply →",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

/**
 * Full Estimate Templates library modal bottom sheet with search, category filter,
 * expandable line-item previews, and Apply / New Estimate / Edit / Delete actions.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EstimateTemplatesLibrarySheet(
    templates: List<EstimateTemplateSummary>,
    canSaveCurrentEstimate: Boolean,
    isAdmin: Boolean = true,
    onApplyTemplate: (EstimateTemplateSummary, TemplateApplyMode?) -> Unit,
    onSaveCurrentAsTemplate: () -> Unit,
    onEditTemplate: (EstimateTemplateEntity) -> Unit,
    onDeleteTemplate: (EstimateTemplateEntity) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var searchQuery by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf("All") }
    var pendingDeleteTemplate by remember { mutableStateOf<EstimateTemplateEntity?>(null) }

    val categories = remember(templates) {
        listOf("All") + templates.map { it.template.category }.distinct().sorted()
    }

    val filtered = remember(templates, searchQuery, selectedCategory) {
        val q = searchQuery.trim().lowercase()
        templates.filter { summary ->
            val catMatch = selectedCategory == "All" ||
                summary.template.category.equals(selectedCategory, ignoreCase = true)
            val queryMatch = q.isEmpty() ||
                summary.template.name.lowercase().contains(q) ||
                summary.template.description.lowercase().contains(q) ||
                summary.template.category.lowercase().contains(q) ||
                summary.items.any { it.itemName.lowercase().contains(q) }
            catMatch && queryMatch
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.templates_title),
                        style = MaterialTheme.typography.titleLarge
                    )
                    Text(
                        text = "Prices auto-sync to your local Price Book & current labor rate",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                FilledTonalButton(
                    onClick = {
                        onDismiss()
                        onSaveCurrentAsTemplate()
                    },
                    enabled = canSaveCurrentEstimate,
                    modifier = Modifier
                        .height(44.dp)
                        .testTag("sheet_save_template_button")
                ) {
                    Icon(Icons.Default.BookmarkAdd, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Save Current")
                }
            }

            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = "Search templates") },
                placeholder = { Text("Search templates or materials…") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("templates_search_input")
            )

            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(categories) { cat ->
                    FilterChip(
                        selected = selectedCategory == cat,
                        onClick = { selectedCategory = cat },
                        label = { Text(cat) }
                    )
                }
            }

            if (filtered.isEmpty()) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = "No matching templates found. Save your current estimate as a template or clear your search filter.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(20.dp)
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 460.dp),
                    contentPadding = PaddingValues(bottom = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(filtered, key = { it.template.id }) { summary ->
                        TemplateLibraryItemCard(
                            summary = summary,
                            isAdmin = isAdmin,
                            onApplyToCurrent = { onApplyTemplate(summary, null) },
                            onCreateNewEstimate = {
                                onApplyTemplate(summary, TemplateApplyMode.CREATE_NEW_ESTIMATE)
                            },
                            onEdit = { onEditTemplate(summary.template) },
                            onDelete = { pendingDeleteTemplate = summary.template }
                        )
                    }
                }
            }
        }
    }

    if (isAdmin) {
        pendingDeleteTemplate?.let { template ->
            DeleteConfirmationDialog(
                entityLabel = "Template / Assembly",
                itemName = template.name,
                consequenceDetail = "This removes the saved assembly from your company library. Estimates already created from it will not be affected.",
                testTagPrefix = "delete_template_${template.id}",
                onConfirm = {
                    onDeleteTemplate(template)
                    pendingDeleteTemplate = null
                },
                onDismiss = { pendingDeleteTemplate = null }
            )
        }
    }
}

@Composable
private fun TemplateLibraryItemCard(
    summary: EstimateTemplateSummary,
    isAdmin: Boolean,
    onApplyToCurrent: () -> Unit,
    onCreateNewEstimate: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit
) {
    var expanded by remember { mutableStateOf(false) }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("template_library_item_${summary.template.id}")
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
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
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        StatusChip(
                            text = summary.template.category,
                            container = MaterialTheme.colorScheme.secondaryContainer,
                            content = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                        if (summary.template.isStarter) {
                            StatusChip(
                                text = "Starter",
                                container = MaterialTheme.colorScheme.tertiaryContainer,
                                content = MaterialTheme.colorScheme.onTertiaryContainer
                            )
                        }
                    }
                    Text(
                        text = summary.template.name,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                    )
                    if (summary.template.description.isNotBlank()) {
                        Text(
                            text = summary.template.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = if (expanded) 4 else 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = EstimateCalculator.formatCurrency(summary.estimatedGrandTotal),
                        style = MonoNumberMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = "${summary.itemCount} items • ${EstimateCalculator.formatDecimal(summary.totalLaborHours)} hrs",
                        style = MonoNumberSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Expandable line items preview
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expanded = !expanded }
                    .padding(vertical = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (expanded) "Hide pre-defined line items" else "Preview ${summary.itemCount} pre-defined line items",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                Icon(
                    imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = if (expanded) "Collapse items" else "Expand items",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
            }

            AnimatedVisibility(visible = expanded) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    summary.items.forEach { item ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 2.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.itemName,
                                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${item.category} • ${EstimateCalculator.formatDecimal(item.qty)} ${item.unit}" +
                                        if (item.laborHours > 0.0) " • ${EstimateCalculator.formatDecimal(item.laborHours)} hrs" else "",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(
                                text = EstimateCalculator.formatCurrency(item.unitMaterialCost),
                                style = MonoNumberSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = onApplyToCurrent,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    modifier = Modifier
                        .weight(1.1f)
                        .height(44.dp)
                        .testTag("template_apply_button_${summary.template.id}")
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Apply", maxLines = 1)
                }
                OutlinedButton(
                    onClick = onCreateNewEstimate,
                    modifier = Modifier
                        .weight(1.2f)
                        .height(44.dp)
                        .testTag("template_new_job_button_${summary.template.id}")
                ) {
                    Icon(Icons.Default.PostAdd, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("New Job", maxLines = 1)
                }
                IconButton(
                    onClick = onEdit,
                    modifier = Modifier.size(44.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Edit,
                        contentDescription = "Edit template",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (isAdmin) {
                    IconButton(
                        onClick = onDelete,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("template_delete_button_${summary.template.id}")
                    ) {
                        Icon(
                            imageVector = Icons.Default.DeleteOutline,
                            contentDescription = "Delete template",
                            tint = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        }
    }
}

/**
 * Dialog for saving the active estimate as a new template OR editing an existing template's metadata.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SaveOrEditTemplateDialog(
    editingTemplate: EstimateTemplateEntity?,
    defaultName: String,
    defaultDescription: String,
    itemCountPreview: Int,
    onSave: (name: String, category: String, description: String) -> Unit,
    onDismiss: () -> Unit
) {
    var name by remember(editingTemplate?.id, defaultName) {
        mutableStateOf(editingTemplate?.name ?: defaultName)
    }
    var category by remember(editingTemplate?.id) {
        mutableStateOf(editingTemplate?.category ?: "Remodel")
    }
    var catExpanded by remember { mutableStateOf(false) }
    var description by remember(editingTemplate?.id, defaultDescription) {
        mutableStateOf(editingTemplate?.description ?: defaultDescription)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = stringResource(
                    if (editingTemplate == null) R.string.templates_save_dialog_title
                    else R.string.templates_edit_dialog_title
                )
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (editingTemplate == null) {
                    Text(
                        text = "Saves all $itemCountPreview line item(s), quantities, waste %, labor hours, and SKU links from the current estimate for 1-tap reuse.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Template Name") },
                    placeholder = { Text("e.g. Standard Bathroom Remodel") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("template_name_input")
                )
                ExposedDropdownMenuBox(
                    expanded = catExpanded,
                    onExpandedChange = { catExpanded = it }
                ) {
                    OutlinedTextField(
                        value = category,
                        onValueChange = { category = it },
                        label = { Text("Project Category") },
                        trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = catExpanded) },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .menuAnchor(MenuAnchorType.PrimaryEditable)
                    )
                    ExposedDropdownMenu(
                        expanded = catExpanded,
                        onDismissRequest = { catExpanded = false }
                    ) {
                        StarterEstimateTemplates.TEMPLATE_CATEGORIES.forEach { cat ->
                            DropdownMenuItem(
                                text = { Text(cat) },
                                onClick = {
                                    category = cat
                                    catExpanded = false
                                }
                            )
                        }
                    }
                }
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Default Scope Summary (Optional)") },
                    placeholder = { Text("Short description pre-filled into Field Scope Notes") },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("template_description_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(name.trim(), category.trim(), description.trim()) },
                enabled = name.isNotBlank(),
                modifier = Modifier.testTag("template_save_confirm_button")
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

/**
 * Confirmation dialog shown when applying a template onto an estimate that already has line items,
 * letting the contractor choose Append, Replace, or Start New Estimate.
 */
@Composable
fun ApplyTemplateModeDialog(
    summary: EstimateTemplateSummary,
    existingItemCount: Int,
    onSelectMode: (TemplateApplyMode) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Apply \"${summary.template.name}\"?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Your active estimate already has $existingItemCount line item(s). Choose how you want to add these ${summary.itemCount} template items:",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Button(
                    onClick = { onSelectMode(TemplateApplyMode.APPEND_TO_CURRENT) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("template_mode_append_button")
                ) {
                    Text("Append to Current Estimate")
                }
                FilledTonalButton(
                    onClick = { onSelectMode(TemplateApplyMode.CREATE_NEW_ESTIMATE) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("template_mode_new_estimate_button")
                ) {
                    Text("Start New Estimate from Template")
                }
                OutlinedButton(
                    onClick = { onSelectMode(TemplateApplyMode.REPLACE_CURRENT) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("template_mode_replace_button")
                ) {
                    Text("Replace Current Line Items")
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}
