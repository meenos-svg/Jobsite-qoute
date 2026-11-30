package com.example.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Notes
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddAPhoto
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.BookmarkAdd
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Thunderstorm
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.EstimateStatus
import com.example.data.ScopeStatus
import com.example.domain.WeatherDelaySeverity

enum class EstimateWorkspaceSection(val label: String) {
    QUOTE("Quote"),
    SCOPE("Scope"),
    FIELD("Field"),
    INVOICE("Invoice"),
    DETAILS("Details")
}

/**
 * Compact sticky top header + 4-section workspace switcher for the Estimate tab,
 * keeping Job context, Scope Status, Deal Status, last-updated attribution, and Field Scope 1 tap away.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EstimateWorkspaceHeaderBar(
    projectTitle: String,
    clientName: String,
    jobAddress: String,
    status: EstimateStatus,
    scopeStatus: ScopeStatus,
    lastUpdatedByName: String,
    updatedAtMs: Long,
    activeSection: EstimateWorkspaceSection,
    lineItemCount: Int,
    fieldCaptureCount: Int,
    hasWeatherAlert: Boolean,
    onSelectSection: (EstimateWorkspaceSection) -> Unit,
    onUpdateStatus: (EstimateStatus) -> Unit,
    onUpdateScopeStatus: (ScopeStatus) -> Unit,
    onTapEditDetails: () -> Unit,
    isAdmin: Boolean = true,
    photoCount: Int = 0,
    onAddJobPhoto: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val attributionText = formatLastUpdatedAttribution(lastUpdatedByName, updatedAtMs)
    val visibleSections = if (isAdmin) {
        EstimateWorkspaceSection.entries
    } else {
        listOf(
            EstimateWorkspaceSection.SCOPE,
            EstimateWorkspaceSection.FIELD,
            EstimateWorkspaceSection.DETAILS
        )
    }

    Surface(
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 2.dp,
        shadowElevation = 1.dp,
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Compact Job Summary Row + Attribution + Quick "+ Add Photo" CTA
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onTapEditDetails)
                        .padding(vertical = 2.dp)
                        .testTag("estimate_compact_header"),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = projectTitle.trim().ifBlank { "Untitled Estimate" },
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (isAdmin) {
                            Icon(
                                imageVector = Icons.Default.Edit,
                                contentDescription = "Edit project details",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                    val metaText = listOfNotNull(
                        clientName.trim().ifBlank { null },
                        jobAddress.trim().ifBlank { null }
                    ).joinToString(" • ").ifBlank { "Tap to add client & job address" }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.LocationOn,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = metaText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = attributionText,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("estimate_last_updated_badge")
                    )
                }

                if (onAddJobPhoto != null) {
                    Surface(
                        onClick = onAddJobPhoto,
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("job_overview_add_photo_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.AddAPhoto,
                                contentDescription = stringResource(R.string.job_photos_add_cta),
                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.size(17.dp)
                            )
                            Text(
                                text = if (photoCount > 0) {
                                    "${stringResource(R.string.job_photos_add_cta)} ($photoCount)"
                                } else {
                                    stringResource(R.string.job_photos_add_cta)
                                },
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
            }

            // Scope Status + Deal Status Chips Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                ScopeStatusDropdownChip(
                    scopeStatus = scopeStatus,
                    onSelectScopeStatus = onUpdateScopeStatus,
                    testTag = "estimate_header_scope_status_chip"
                )
                if (isAdmin) {
                    EstimateStatusDropdownChip(
                        status = status,
                        onSelectStatus = onUpdateStatus,
                        testTag = "estimate_header_status_chip"
                    )
                } else {
                    StatusChip(
                        text = status.label,
                        container = MaterialTheme.colorScheme.surfaceContainerHigh,
                        content = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Role-Aware Workspace Switcher (Admins: Quote | Scope | Field | Details; Crew: Scope | Field | Details)
            SingleChoiceSegmentedButtonRow(
                modifier = Modifier.fillMaxWidth()
            ) {
                visibleSections.forEachIndexed { idx, section ->
                    val label = when (section) {
                        EstimateWorkspaceSection.QUOTE -> if (lineItemCount > 0) "Quote ($lineItemCount)" else "Quote"
                        EstimateWorkspaceSection.SCOPE -> "Scope"
                        EstimateWorkspaceSection.FIELD -> if (fieldCaptureCount > 0) "Field ($fieldCaptureCount)" else "Field"
                        EstimateWorkspaceSection.INVOICE -> "Invoice"
                        EstimateWorkspaceSection.DETAILS -> if (hasWeatherAlert) "Details • !" else "Details"
                    }
                    SegmentedButton(
                        selected = activeSection == section,
                        onClick = { onSelectSection(section) },
                        shape = SegmentedButtonDefaults.itemShape(
                            index = idx,
                            count = visibleSections.size
                        ),
                        modifier = Modifier.testTag("estimate_section_${section.name.lowercase()}")
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

/**
 * Compact 1-line contextual weather delay alert strip shown on the Quote view
 * only when rain/freeze/heat risk is detected for the project address.
 */
@Composable
fun WeatherRiskCompactStrip(
    weatherState: WeatherUiState.Loaded,
    onViewForecast: () -> Unit,
    modifier: Modifier = Modifier
) {
    val isHighRisk = weatherState.assessment.overallRisk == WeatherDelaySeverity.DELAY_LIKELY
    val bg = if (isHighRisk) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.primaryContainer
    val fg = if (isHighRisk) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onPrimaryContainer

    Surface(
        onClick = onViewForecast,
        color = bg,
        shape = MaterialTheme.shapes.medium,
        modifier = modifier
            .fillMaxWidth()
            .testTag("weather_compact_alert_strip")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = if (isHighRisk) Icons.Default.Thunderstorm else Icons.Default.WarningAmber,
                contentDescription = "Weather delay warning",
                tint = fg,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = weatherState.assessment.headlineWarning,
                style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                color = fg,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Icon(
                imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                contentDescription = "View 7-day forecast",
                tint = fg,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

/**
 * Guided 2x2 quick-start card shown on the Quote screen when an estimate has no line items yet,
 * giving contractors 4 obvious 1-tap starting paths.
 */
@Composable
fun EstimateQuickStartGrid(
    templateCount: Int,
    onOpenTemplates: () -> Unit,
    onOpenAiTakeoff: () -> Unit,
    onOpenBarcodeScanner: () -> Unit,
    onAddManualItem: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shape = MaterialTheme.shapes.large,
        modifier = modifier
            .fillMaxWidth()
            .testTag("estimate_quick_start_grid")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.ux_quickstart_title),
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    InfoTip(HelpTopics.QuickStart)
                }
                Text(
                    text = stringResource(R.string.ux_quickstart_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                QuickStartTile(
                    icon = Icons.Default.Layers,
                    title = "Use Template",
                    subtitle = "$templateCount saved scopes",
                    onClick = onOpenTemplates,
                    testTag = "quickstart_templates_tile",
                    modifier = Modifier.weight(1f)
                )
                QuickStartTile(
                    icon = Icons.Default.AutoAwesome,
                    title = "AI Photo Takeoff",
                    subtitle = "Extract from photos",
                    onClick = onOpenAiTakeoff,
                    testTag = "quickstart_ai_tile",
                    modifier = Modifier.weight(1f)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                QuickStartTile(
                    icon = Icons.Default.QrCodeScanner,
                    title = "Scan Label / QR",
                    subtitle = "Match product SKU",
                    onClick = onOpenBarcodeScanner,
                    testTag = "quickstart_scan_tile",
                    modifier = Modifier.weight(1f)
                )
                QuickStartTile(
                    icon = Icons.Default.Add,
                    title = "Add Line Item",
                    subtitle = "Manual material/labor",
                    onClick = onAddManualItem,
                    testTag = "quickstart_manual_tile",
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun QuickStartTile(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shape = MaterialTheme.shapes.medium,
        modifier = modifier.testTag(testTag)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp)
            )
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Compact 1-tap action strip displayed above line items on the Quote view so common actions
 * remain effortlessly reachable without scrolling to other sections.
 */
@Composable
fun QuoteQuickActionStrip(
    canSaveTemplate: Boolean,
    onAddManualItem: () -> Unit,
    onOpenTemplates: () -> Unit,
    onScanLabel: () -> Unit,
    onSaveAsTemplate: () -> Unit,
    onOpenFieldCapture: () -> Unit,
    modifier: Modifier = Modifier
) {
    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier.fillMaxWidth()
    ) {
        item {
            FilledTonalButton(
                onClick = onAddManualItem,
                modifier = Modifier
                    .height(48.dp)
                    .testTag("add_line_item_button")
            ) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(5.dp))
                Text(stringResource(R.string.estimate_add_row))
            }
        }
        item {
            OutlinedButton(
                onClick = onOpenTemplates,
                modifier = Modifier
                    .height(48.dp)
                    .testTag("quick_bar_templates_button")
            ) {
                Icon(Icons.Default.Layers, contentDescription = null, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(5.dp))
                Text("Templates")
            }
        }
        item {
            OutlinedButton(
                onClick = onScanLabel,
                modifier = Modifier
                    .height(48.dp)
                    .testTag("estimate_scan_barcode_button")
            ) {
                Icon(Icons.Default.QrCodeScanner, contentDescription = null, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(5.dp))
                Text("Scan Label")
            }
        }
        if (canSaveTemplate) {
            item {
                OutlinedButton(
                    onClick = onSaveAsTemplate,
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("quick_bar_save_template_button")
                ) {
                    Icon(Icons.Default.BookmarkAdd, contentDescription = null, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("Save Template")
                }
            }
        }
        item {
            OutlinedButton(
                onClick = onOpenFieldCapture,
                modifier = Modifier
                    .height(48.dp)
                    .testTag("quick_bar_ai_takeoff_button")
            ) {
                Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(5.dp))
                Text("AI Takeoff")
            }
        }
    }
}

/**
 * Quick summary & jump chips at the top of the Field Capture section so users can hop straight
 * to Voice Memos, Quick Notes, or the Project Photo Gallery.
 */
@Composable
fun FieldCaptureQuickJumpRow(
    galleryPhotoCount: Int,
    voiceMemoCount: Int,
    quickNoteCount: Int,
    onJumpToIndex: (Int) -> Unit,
    onOpenPhotos: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    LazyRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier.fillMaxWidth()
    ) {
        if (onOpenPhotos != null) {
            item {
                FieldJumpPill(
                    icon = Icons.Default.PhotoLibrary,
                    label = "Photos ($galleryPhotoCount)",
                    onClick = onOpenPhotos
                )
            }
        }
        item {
            FieldJumpPill(
                icon = Icons.Default.Mic,
                label = "Voice ($voiceMemoCount)",
                onClick = { onJumpToIndex(1) }
            )
        }
        item {
            FieldJumpPill(
                icon = Icons.AutoMirrored.Filled.Notes,
                label = "Notes ($quickNoteCount)",
                onClick = { onJumpToIndex(2) }
            )
        }
    }
}

@Composable
private fun FieldJumpPill(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shape = RoundedCornerShape(10.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}
