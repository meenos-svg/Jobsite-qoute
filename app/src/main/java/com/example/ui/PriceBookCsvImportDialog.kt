package com.example.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.TableView
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.EstimateCalculator
import com.example.domain.PriceBookCsvImporter
import com.example.ui.theme.MonoNumberMedium
import com.example.ui.theme.MonoNumberSmall
import com.example.ui.theme.ProfitGreen
import com.example.ui.theme.ProfitGreenBright
import com.example.ui.theme.ProfitGreenContainer
import com.example.ui.theme.ProfitGreenDarkContainer
import com.example.ui.theme.ProfitGreenOnContainer
import com.example.ui.theme.ProfitGreenOnDarkContainer

enum class CsvImportInputMode {
    UPLOAD_FILE,
    PASTE_TEXT
}

sealed interface CsvImportSyncState {
    data object Idle : CsvImportSyncState
    data class Syncing(val itemCount: Int) : CsvImportSyncState
    data class Synced(
        val syncedCount: Int,
        val newCount: Int,
        val updateCount: Int,
        val companyName: String,
        val firestorePath: String
    ) : CsvImportSyncState

    data class Error(
        val savedLocallyCount: Int,
        val errorMessage: String
    ) : CsvImportSyncState
}

data class PendingCsvImportState(
    val inputMode: CsvImportInputMode = CsvImportInputMode.UPLOAD_FILE,
    val pastedCsvText: String = "",
    val parseError: String? = null,
    val table: PriceBookCsvImporter.CsvTable? = null,
    val mapping: PriceBookCsvImporter.CsvColumnMapping? = null,
    val preview: PriceBookCsvImporter.CsvPreviewResult? = null,
    val syncState: CsvImportSyncState = CsvImportSyncState.Idle
) {
    val isInReviewStage: Boolean
        get() = table != null && mapping != null && preview != null && syncState is CsvImportSyncState.Idle
}

/**
 * Interactive CSV spreadsheet import modal supporting both file upload and Paste CSV Text,
 * column mapping (including standardized `lowes_item_number`), mapped row preview, and direct
 * Firestore batch sync confirmation showing exact items written or exact error details.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PriceBookCsvImportDialog(
    importState: PendingCsvImportState,
    onSelectInputMode: (CsvImportInputMode) -> Unit,
    onPastedTextChange: (String) -> Unit,
    onPickCsvFile: () -> Unit,
    onDownloadTemplate: () -> Unit,
    onParsePastedCsv: () -> Unit,
    onBackToInput: () -> Unit,
    onUpdateMapping: (PriceBookCsvImporter.CsvColumnMapping) -> Unit,
    onConfirmImport: () -> Unit,
    onRetrySync: () -> Unit,
    onDismiss: () -> Unit
) {
    val darkTheme = isSystemInDarkTheme()
    val profitContainer = if (darkTheme) ProfitGreenDarkContainer else ProfitGreenContainer
    val profitOnContainer = if (darkTheme) ProfitGreenOnDarkContainer else ProfitGreenOnContainer
    val profitAccent = if (darkTheme) ProfitGreenBright else ProfitGreen
    @Suppress("DEPRECATION")
    val clipboardManager = LocalClipboardManager.current

    val syncState = importState.syncState
    val table = importState.table
    val mapping = importState.mapping
    val preview = importState.preview
    var showColumnMapper by remember(table) {
        mutableStateOf(mapping != null && (mapping.nameCol == null || mapping.unitCostCol == null))
    }

    val titleText = when {
        syncState is CsvImportSyncState.Syncing -> "Syncing Price Book…"
        syncState is CsvImportSyncState.Synced -> "Price Book Synced"
        syncState is CsvImportSyncState.Error -> "Sync Attention Needed"
        importState.isInReviewStage -> stringResource(R.string.pricebook_csv_review_title)
        else -> stringResource(R.string.pricebook_csv_modal_title)
    }

    AlertDialog(
        onDismissRequest = {
            if (syncState !is CsvImportSyncState.Syncing) onDismiss()
        },
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = when (syncState) {
                        is CsvImportSyncState.Synced -> Icons.Default.CloudDone
                        is CsvImportSyncState.Error -> Icons.Default.ErrorOutline
                        else -> Icons.Default.TableView
                    },
                    contentDescription = null,
                    tint = when (syncState) {
                        is CsvImportSyncState.Synced -> profitAccent
                        is CsvImportSyncState.Error -> MaterialTheme.colorScheme.error
                        else -> MaterialTheme.colorScheme.primary
                    }
                )
                Column {
                    Text(
                        text = titleText,
                        style = MaterialTheme.typography.titleLarge
                    )
                    if (table != null && syncState is CsvImportSyncState.Idle) {
                        Text(
                            text = "${table.fileName} • ${table.rows.size} row(s)",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 460.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                when (syncState) {
                    is CsvImportSyncState.Syncing -> {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("csv_import_syncing_panel")
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(28.dp),
                                    strokeWidth = 3.dp
                                )
                                Text(
                                    text = "Syncing ${syncState.itemCount} item(s) to Company Price Book…",
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold)
                                )
                                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                                Text(
                                    text = "Writing lowes_item_number documents with merge enabled (leading zeros preserved).",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    is CsvImportSyncState.Synced -> {
                        val itemWord = if (syncState.syncedCount == 1) "item" else "items"
                        Surface(
                            color = profitContainer,
                            border = BorderStroke(1.dp, profitAccent.copy(alpha = 0.5f)),
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("csv_import_synced_confirmation")
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "Synced ${syncState.syncedCount} $itemWord to Company Price Book",
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                    color = profitOnContainer
                                )
                                Text(
                                    text = "${syncState.newCount} new • ${syncState.updateCount} updated existing items",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = profitOnContainer.copy(alpha = 0.9f)
                                )
                                Text(
                                    text = "${syncState.companyName} • ${syncState.firestorePath}",
                                    style = MonoNumberSmall,
                                    color = profitOnContainer.copy(alpha = 0.8f)
                                )
                            }
                        }
                    }

                    is CsvImportSyncState.Error -> {
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.4f)),
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("csv_import_sync_error")
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    text = "Firestore Write Failed",
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                                Text(
                                    text = syncState.errorMessage,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                                if (syncState.savedLocallyCount > 0) {
                                    Text(
                                        text = "Saved ${syncState.savedLocallyCount} item(s) locally on this device. Tap Retry Sync to push to Firestore.",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.85f)
                                    )
                                }
                            }
                        }
                    }

                    is CsvImportSyncState.Idle -> {
                        if (table == null || mapping == null || preview == null) {
                            // Stage 1: Input selector (Upload File vs. Paste CSV Text)
                            SingleChoiceSegmentedButtonRow(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("csv_import_mode_toggle")
                            ) {
                                SegmentedButton(
                                    selected = importState.inputMode == CsvImportInputMode.UPLOAD_FILE,
                                    onClick = { onSelectInputMode(CsvImportInputMode.UPLOAD_FILE) },
                                    shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                                    modifier = Modifier.testTag("csv_mode_upload_tab")
                                ) {
                                    Text(stringResource(R.string.pricebook_csv_upload_tab), maxLines = 1)
                                }
                                SegmentedButton(
                                    selected = importState.inputMode == CsvImportInputMode.PASTE_TEXT,
                                    onClick = { onSelectInputMode(CsvImportInputMode.PASTE_TEXT) },
                                    shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                                    modifier = Modifier.testTag("csv_mode_paste_tab")
                                ) {
                                    Text(stringResource(R.string.pricebook_csv_paste_tab), maxLines = 1)
                                }
                            }

                            if (!importState.parseError.isNullOrBlank()) {
                                Surface(
                                    color = MaterialTheme.colorScheme.errorContainer,
                                    shape = MaterialTheme.shapes.small,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("csv_parse_error_banner")
                                ) {
                                    Row(
                                        modifier = Modifier.padding(10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.ErrorOutline,
                                            contentDescription = "CSV parse error",
                                            tint = MaterialTheme.colorScheme.onErrorContainer,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Text(
                                            text = importState.parseError,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onErrorContainer
                                        )
                                    }
                                }
                            }

                            if (importState.inputMode == CsvImportInputMode.UPLOAD_FILE) {
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                    shape = MaterialTheme.shapes.medium,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(14.dp),
                                        verticalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Text(
                                            text = "Select a .csv or .tsv spreadsheet to merge into your Company Price Book.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Text(
                                            text = "Recognized columns: lowes_item_number, item_name, category, unit, unit_cost, default_labor_hrs, source_note (also accepts legacy sku / sku_code exports; blank rows auto-generate CUSTOM-XXXX).",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        Button(
                                            onClick = onPickCsvFile,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(48.dp)
                                                .testTag("csv_pick_file_button")
                                        ) {
                                            Icon(Icons.Default.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.width(8.dp))
                                            Text(stringResource(R.string.pricebook_csv_pick_file))
                                        }
                                        OutlinedButton(
                                            onClick = onDownloadTemplate,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(48.dp)
                                                .testTag("csv_modal_download_template_button")
                                        ) {
                                            Icon(Icons.Default.TableView, contentDescription = null, modifier = Modifier.size(18.dp))
                                            Spacer(Modifier.width(8.dp))
                                            Text("Download Sample CSV Template")
                                        }
                                    }
                                }
                            } else {
                                // Paste CSV Text Mode
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "Paste CSV or tab-separated rows below:",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.weight(1f)
                                    )
                                    FilledTonalButton(
                                        onClick = {
                                            val clip = clipboardManager.getText()?.text.orEmpty()
                                            if (clip.isNotBlank()) {
                                                onPastedTextChange(clip)
                                            }
                                        },
                                        modifier = Modifier
                                            .height(48.dp)
                                            .testTag("csv_paste_clipboard_button")
                                    ) {
                                        Icon(Icons.Default.ContentPaste, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text(stringResource(R.string.pricebook_csv_paste_clipboard))
                                    }
                                }

                                OutlinedTextField(
                                    value = importState.pastedCsvText,
                                    onValueChange = onPastedTextChange,
                                    label = { Text("CSV Text") },
                                    placeholder = {
                                        Text(
                                            "lowes_item_number,item_name,category,unit,unit_cost,default_labor_hrs\n" +
                                                "00006014,\"2x4x10 Framing Stud\",Framing,board,5.25,0.12"
                                        )
                                    },
                                    minLines = 6,
                                    maxLines = 10,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("csv_paste_text_input")
                                )

                                Text(
                                    text = "Supports comma, tab, or semicolon delimiters. Preserves leading zeros on lowes_item_number and accepts legacy sku / sku_code columns.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        } else {
                            // Stage 2: Review & Column Mapping
                            Surface(
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                shape = MaterialTheme.shapes.medium,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("csv_import_summary_banner")
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column {
                                        Text(
                                            text = "${preview.validItems.size} material(s) ready to sync",
                                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                            color = MaterialTheme.colorScheme.onSecondaryContainer
                                        )
                                        Text(
                                            text = "${preview.newCount} new • ${preview.updateCount} updating existing items" +
                                                if (preview.skippedRowCount > 0) " • ${preview.skippedRowCount} skipped" else "",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f)
                                        )
                                    }
                                }
                            }

                            if (preview.warnings.isNotEmpty()) {
                                Surface(
                                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                                    shape = MaterialTheme.shapes.small,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier.padding(10.dp),
                                        verticalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        preview.warnings.forEach { warning ->
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.WarningAmber,
                                                    contentDescription = "Warning",
                                                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                                Text(
                                                    text = warning,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            // Collapsible Column Mapping Section
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                shape = MaterialTheme.shapes.medium,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.fillMaxWidth()) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { showColumnMapper = !showColumnMapper }
                                            .padding(horizontal = 12.dp, vertical = 10.dp)
                                            .testTag("csv_toggle_column_mapper"),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Tune,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Column {
                                                Text(
                                                    text = stringResource(R.string.pricebook_csv_column_mapping),
                                                    style = MaterialTheme.typography.labelLarge
                                                )
                                                Text(
                                                    text = "${table.headers.size} spreadsheet column(s) detected",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                        Icon(
                                            imageVector = if (showColumnMapper) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                            contentDescription = if (showColumnMapper) "Collapse column mapping" else "Expand column mapping",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }

                                    AnimatedVisibility(visible = showColumnMapper) {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                                            verticalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                            CsvColumnDropdown(
                                                label = "Material Name (Required)",
                                                headers = table.headers,
                                                selectedIndex = mapping.nameCol,
                                                unmappedLabel = "Not Mapped",
                                                onSelect = { onUpdateMapping(mapping.copy(nameCol = it)) }
                                            )
                                            CsvColumnDropdown(
                                                label = "Lowe's Item # (Primary Key / Doc ID)",
                                                headers = table.headers,
                                                selectedIndex = mapping.lowesItemNumberCol,
                                                unmappedLabel = "Auto-generate CUSTOM-XXXX",
                                                onSelect = { onUpdateMapping(mapping.copy(lowesItemNumberCol = it)) }
                                            )
                                            CsvColumnDropdown(
                                                label = "Unit Cost ($)",
                                                headers = table.headers,
                                                selectedIndex = mapping.unitCostCol,
                                                unmappedLabel = "Default $0.00",
                                                onSelect = { onUpdateMapping(mapping.copy(unitCostCol = it)) }
                                            )
                                            CsvColumnDropdown(
                                                label = "Category",
                                                headers = table.headers,
                                                selectedIndex = mapping.categoryCol,
                                                unmappedLabel = "Auto-detect from name",
                                                onSelect = { onUpdateMapping(mapping.copy(categoryCol = it)) }
                                            )
                                            CsvColumnDropdown(
                                                label = "Unit of Measure",
                                                headers = table.headers,
                                                selectedIndex = mapping.unitCol,
                                                unmappedLabel = "Auto-detect from name",
                                                onSelect = { onUpdateMapping(mapping.copy(unitCol = it)) }
                                            )
                                            CsvColumnDropdown(
                                                label = "Default Labor Hrs / Unit",
                                                headers = table.headers,
                                                selectedIndex = mapping.laborHrsCol,
                                                unmappedLabel = "Default 0.0 hrs",
                                                onSelect = { onUpdateMapping(mapping.copy(laborHrsCol = it)) }
                                            )
                                            CsvColumnDropdown(
                                                label = "Source / Vendor Note",
                                                headers = table.headers,
                                                selectedIndex = mapping.sourceNoteCol,
                                                unmappedLabel = "Use CSV source name",
                                                onSelect = { onUpdateMapping(mapping.copy(sourceNoteCol = it)) }
                                            )
                                        }
                                    }
                                }
                            }

                            // Preview of mapped Price Book entities
                            if (preview.mappedRows.isNotEmpty()) {
                                Text(
                                    text = if (preview.mappedRows.size > 10) {
                                        "Mapped Preview (showing first 10 of ${preview.mappedRows.size})"
                                    } else {
                                        "Mapped Preview (${preview.mappedRows.size})"
                                    },
                                    style = MaterialTheme.typography.labelLarge
                                )

                                preview.mappedRows.take(10).forEach { row ->
                                    val item = row.entity
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 4.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(
                                            modifier = Modifier.weight(1f),
                                            verticalArrangement = Arrangement.spacedBy(2.dp)
                                        ) {
                                            FlowRow(
                                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                                verticalArrangement = Arrangement.spacedBy(4.dp)
                                            ) {
                                                StatusChip(
                                                    text = item.displayBadge,
                                                    container = if (item.isCustomItemId) {
                                                        MaterialTheme.colorScheme.secondaryContainer
                                                    } else {
                                                        MaterialTheme.colorScheme.tertiaryContainer
                                                    },
                                                    content = if (item.isCustomItemId) {
                                                        MaterialTheme.colorScheme.onSecondaryContainer
                                                    } else {
                                                        MaterialTheme.colorScheme.onTertiaryContainer
                                                    }
                                                )
                                                StatusChip(
                                                    text = if (row.isUpdate) "Update" else "New",
                                                    container = if (row.isUpdate) {
                                                        MaterialTheme.colorScheme.primaryContainer
                                                    } else {
                                                        MaterialTheme.colorScheme.surfaceVariant
                                                    },
                                                    content = if (row.isUpdate) {
                                                        MaterialTheme.colorScheme.onPrimaryContainer
                                                    } else {
                                                        MaterialTheme.colorScheme.onSurfaceVariant
                                                    }
                                                )
                                            }
                                            Text(
                                                text = item.itemName,
                                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = "${item.category} • ${EstimateCalculator.formatDecimal(item.defaultLaborHrs)} hr/${item.unit}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        Spacer(Modifier.width(8.dp))
                                        Column(horizontalAlignment = Alignment.End) {
                                            Text(
                                                text = EstimateCalculator.formatCurrency(item.unitCost),
                                                style = MonoNumberMedium
                                            )
                                            Text(
                                                text = "/ ${item.unit}",
                                                style = MonoNumberSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            when (syncState) {
                is CsvImportSyncState.Syncing -> Unit
                is CsvImportSyncState.Synced -> {
                    Button(
                        onClick = onDismiss,
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("csv_import_done_button")
                    ) {
                        Text("Done")
                    }
                }

                is CsvImportSyncState.Error -> {
                    Button(
                        onClick = onRetrySync,
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("csv_import_retry_sync_button")
                    ) {
                        Text("Retry Sync")
                    }
                }

                is CsvImportSyncState.Idle -> {
                    if (preview != null) {
                        Button(
                            onClick = onConfirmImport,
                            enabled = preview.validItems.isNotEmpty(),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            ),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("csv_confirm_import_button")
                        ) {
                            Text("Import & Sync ${preview.validItems.size}")
                        }
                    } else if (importState.inputMode == CsvImportInputMode.PASTE_TEXT) {
                        Button(
                            onClick = onParsePastedCsv,
                            enabled = importState.pastedCsvText.isNotBlank(),
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("csv_parse_pasted_button")
                        ) {
                            Text(stringResource(R.string.pricebook_csv_parse_preview))
                        }
                    }
                }
            }
        },
        dismissButton = {
            when (syncState) {
                is CsvImportSyncState.Syncing -> Unit
                is CsvImportSyncState.Synced -> Unit
                is CsvImportSyncState.Error -> {
                    TextButton(
                        onClick = onDismiss,
                        modifier = Modifier.height(48.dp)
                    ) {
                        Text(stringResource(R.string.action_close))
                    }
                }

                is CsvImportSyncState.Idle -> {
                    if (preview != null) {
                        TextButton(
                            onClick = onBackToInput,
                            modifier = Modifier.height(48.dp)
                        ) {
                            Text("Back")
                        }
                    } else {
                        TextButton(
                            onClick = onDismiss,
                            modifier = Modifier.height(48.dp)
                        ) {
                            Text(stringResource(R.string.action_cancel))
                        }
                    }
                }
            }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CsvColumnDropdown(
    label: String,
    headers: List<String>,
    selectedIndex: Int?,
    unmappedLabel: String,
    onSelect: (Int?) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val displayValue = if (selectedIndex != null && selectedIndex in headers.indices) {
        "${headers[selectedIndex]} (Col ${selectedIndex + 1})"
    } else {
        unmappedLabel
    }

    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { expanded = it }
    ) {
        OutlinedTextField(
            value = displayValue,
            onValueChange = {},
            readOnly = true,
            label = { Text(label) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .menuAnchor(MenuAnchorType.PrimaryNotEditable)
        )
        ExposedDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            DropdownMenuItem(
                text = { Text(unmappedLabel, color = MaterialTheme.colorScheme.onSurfaceVariant) },
                onClick = {
                    onSelect(null)
                    expanded = false
                }
            )
            headers.forEachIndexed { idx, header ->
                DropdownMenuItem(
                    text = { Text("$header (Col ${idx + 1})") },
                    onClick = {
                        onSelect(idx)
                        expanded = false
                    }
                )
            }
        }
    }
}
