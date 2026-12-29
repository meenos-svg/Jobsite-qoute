package com.example.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.material3.TextButton
import androidx.compose.material3.Tab
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.IconButton
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Notes
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Thunderstorm
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.EstimateStatus
import com.example.data.LaborEntryEntity
import com.example.domain.WeatherDelaySeverity

enum class EstimateWorkspaceSection(val label: String) {
    QUOTE("Quote"),
    SCOPE("Scope"),
    FIELD("Field"),
    INVOICE("Invoice")
}

/**
 * The top of the Estimate tab: the job's name (tap to switch jobs), its status, the time clock, and the three dots with
 * everything that isn't used on every quote. The four sections are right under it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EstimateWorkspaceHeaderBar(
    projectTitle: String,
    clientName: String,
    jobAddress: String,
    status: EstimateStatus,
    activeSection: EstimateWorkspaceSection,
    onSelectSection: (EstimateWorkspaceSection) -> Unit,
    onUpdateStatus: (EstimateStatus) -> Unit,
    onOpenJobs: () -> Unit,
    onOpenClock: () -> Unit,
    menu: List<QuoteMenuItem>,
    modifier: Modifier = Modifier,
    isAdmin: Boolean = true,
    /** Change orders the crew sent in that nobody has answered, on any job. */
    waitingRequests: Int = 0,
    runningClock: LaborEntryEntity? = null
) {
    val visibleSections = if (isAdmin) EstimateWorkspaceSection.entries else listOf(EstimateWorkspaceSection.SCOPE, EstimateWorkspaceSection.FIELD)
    var menuOpen by remember { mutableStateOf(false) }
    val now = rememberNow(runningClock != null)
    Surface(color = MaterialTheme.colorScheme.surface, modifier = modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth()) {
            Row(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 6.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Column(
                    Modifier.weight(1f).clip(RoundedCornerShape(8.dp)).clickable(onClickLabel = "Switch jobs", onClick = onOpenJobs)
                        .heightIn(min = 48.dp).testTag("estimate_switcher_button"),
                    verticalArrangement = Arrangement.Center
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            projectTitle.trim().ifBlank { "Untitled Estimate" }, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false)
                        )
                        Icon(Icons.Default.KeyboardArrowDown, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    }
                    if (waitingRequests > 0) Text(
                        if (waitingRequests == 1) "1 change request waiting" else "$waitingRequests change requests waiting",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary, maxLines = 1,
                        overflow = TextOverflow.Ellipsis, modifier = Modifier.testTag("jobs_pending_co_badge")
                    ) else Text(
                        listOf(clientName.trim(), jobAddress.trim()).filter { it.isNotBlank() }.joinToString(", ").ifBlank { "No client yet" },
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                }
                if (isAdmin) EstimateStatusDropdownChip(status = status, onSelectStatus = onUpdateStatus, testTag = "estimate_header_status_chip", short = true)
                else StatusChip(status.shortLabel, MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.colorScheme.onSurfaceVariant)
                if (runningClock != null) TextButton(onClick = onOpenClock, contentPadding = PaddingValues(horizontal = 8.dp), modifier = Modifier.heightIn(min = 48.dp).testTag("header_clock_button")) {
                    Icon(Icons.Default.Timer, contentDescription = "On the clock", modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(formatClock(now - runningClock.startedAt), maxLines = 1, softWrap = false)
                } else IconButton(onClick = onOpenClock, modifier = Modifier.testTag("header_clock_button")) {
                    Icon(Icons.Default.Schedule, contentDescription = "Time clock", tint = MaterialTheme.colorScheme.primary)
                }
                Box {
                    IconButton(onClick = { menuOpen = true }, modifier = Modifier.testTag("estimate_more_button")) { Icon(Icons.Default.MoreVert, contentDescription = "More for this job") }
                    QuoteMenu(menuOpen, menu) { menuOpen = false }
                }
            }
            PrimaryTabRow(selectedTabIndex = visibleSections.indexOf(activeSection).coerceAtLeast(0), containerColor = MaterialTheme.colorScheme.surface) {
                visibleSections.forEach { section ->
                    Tab(
                        selected = activeSection == section, onClick = { onSelectSection(section) },
                        unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        text = { Text(section.label, style = MaterialTheme.typography.titleSmall, maxLines = 1, softWrap = false) },
                        modifier = Modifier.testTag("estimate_section_${section.name.lowercase()}")
                    )
                }
            }
        }
    }
}

internal fun rowArrow(open: Boolean): ImageVector = if (open) Icons.Default.ExpandMore else Icons.AutoMirrored.Filled.KeyboardArrowRight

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
