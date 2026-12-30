package com.example.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Assignment
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Widgets
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.CloudSyncStatus
import com.example.data.LaborEntryEntity

/** Everything that isn't needed every day: one plain row each, no cards. */
@Composable
internal fun MoreTabScreen(
    isAdmin: Boolean,
    priceBookCount: Int,
    priceBookSync: PriceBookSyncState,
    cloudStatus: CloudSyncStatus,
    onOpen: (AppTab) -> Unit,
    onOpenWorkerHours: () -> Unit,
    onOpenDailyLog: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenAccount: () -> Unit,
    lastBackupMs: Long = 0L,
    onOpenBackup: () -> Unit = {},
    /** Null once the clock is on the home screen, or when the phone can't add it from here. */
    onAddClockWidget: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    Column(modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp).testTag("more_tab_screen")) {
        MoreRow(
            Icons.Default.Inventory2, "Price Book",
            when (priceBookSync) {
                PriceBookSyncState.NEEDS_REFRESH -> "Some prices need a refresh"
                PriceBookSyncState.PENDING -> "$priceBookCount items, waiting to sync"
                PriceBookSyncState.SYNCED -> "$priceBookCount items"
            },
            "more_price_book", alert = priceBookSync == PriceBookSyncState.NEEDS_REFRESH
        ) { onOpen(AppTab.PRICE_BOOK) }
        if (isAdmin) MoreRow(Icons.Default.BarChart, "P&L", "Profit by job, overhead and your target margin", "more_profit_loss") { onOpen(AppTab.PROFIT_LOSS) }
        MoreRow(Icons.Default.Schedule, if (isAdmin) "Worker hours" else "My hours", if (isAdmin) "Who's on the clock now, and hours by week" else "Your hours by day and week", "more_worker_hours", onClick = onOpenWorkerHours)
        onAddClockWidget?.let { MoreRow(Icons.Default.Widgets, "Clock on your home screen", "Clock in, lunch and clock out without opening the app", "more_clock_widget", onClick = it) }
        MoreRow(Icons.AutoMirrored.Filled.Assignment, "Daily log", "Today's jobs, or the whole week", "more_daily_log", onClick = onOpenDailyLog)
        MoreRow(Icons.Default.Settings, "Business settings", "Name, logo, phone, licenses and team", "more_settings", onClick = onOpenSettings)
        if (isAdmin) MoreRow(Icons.Default.Save, "Back up everything", lastBackupLabel(lastBackupMs), "more_backup", onClick = onOpenBackup)
        MoreRow(
            Icons.Default.AccountCircle, "Account and syncing",
            when (cloudStatus) {
                CloudSyncStatus.SYNCED -> "All changes synced"
                CloudSyncStatus.SYNCING, CloudSyncStatus.INITIALIZING -> "Syncing"
                CloudSyncStatus.OFFLINE -> "No signal. Changes are saved on this phone"
                CloudSyncStatus.ERROR -> "Syncing has a problem. Tap to see it"
            },
            "more_account", alert = cloudStatus == CloudSyncStatus.ERROR, onClick = onOpenAccount
        )
    }
}

@Composable
private fun MoreRow(icon: ImageVector, title: String, about: String, tag: String, alert: Boolean = false, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).heightIn(min = 72.dp).padding(vertical = 8.dp).testTag(tag),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(26.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(about, style = MaterialTheme.typography.bodyMedium, color = if (alert) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
}

/** The time clock at the top of every screen. Shows the running time while on the clock. */
@Composable
internal fun ClockButton(running: LaborEntryEntity?, onClick: () -> Unit) {
    val now = rememberNow(running != null)
    if (running != null) TextButton(onClick = onClick, contentPadding = PaddingValues(horizontal = 8.dp), modifier = Modifier.heightIn(min = 48.dp).testTag("header_clock_button")) {
        Icon(Icons.Default.Timer, contentDescription = "On the clock", modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(4.dp))
        Text(formatClock(now - running.startedAt), maxLines = 1, softWrap = false)
    } else IconButton(onClick = onClick, modifier = Modifier.testTag("header_clock_button")) {
        Icon(Icons.Default.Schedule, contentDescription = "Time clock", tint = MaterialTheme.colorScheme.primary)
    }
}
