package com.example.ui

import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.material3.Switch
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.selection.toggleable
import com.example.ui.theme.LocalOutdoorMode
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Business
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.CloudCompanyMember
import com.example.data.CloudSyncStatus
import com.example.data.CloudSyncUiState
import com.example.domain.TrainingNotesExporter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountSyncSheet(
    displayName: String,
    email: String,
    syncState: CloudSyncUiState,
    onSyncNow: () -> Unit,
    onCopyInviteCode: (String) -> Unit,
    onRegenerateInviteCode: () -> Unit,
    onUpdateMemberRole: (CloudCompanyMember, String) -> Unit,
    onRemoveMember: (CloudCompanyMember) -> Unit,
    onSaveCustomGeminiKey: (String) -> Unit,
    onTestCustomGeminiKey: (String) -> Unit,
    onClearCustomGeminiKey: () -> Unit,
    onSignOut: () -> Unit,
    onDismiss: () -> Unit,
    onGenerateTrainingNotes: (suspend () -> TrainingNotesExporter.Result)? = null
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val timeFormatter = remember { SimpleDateFormat("h:mm a", Locale.getDefault()) }

    val initials = remember(displayName, email) {
        val source = displayName.trim().ifBlank { email.substringBefore("@").trim() }
        val parts = source.split(Regex("\\s+")).filter { it.isNotEmpty() }
        when {
            parts.isEmpty() -> "JQ"
            parts.size == 1 -> parts[0].take(2).uppercase()
            else -> "${parts.first().first()}${parts.last().first()}".uppercase()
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
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.account_sheet_title),
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f, fill = false)
                )
                InfoTip(HelpTopics.CloudSync)
            }

            // Signed-in profile card
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(46.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary)
                    ) {
                        Text(
                            text = initials,
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = displayName.ifBlank { "Google Account" },
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (email.isNotBlank()) {
                            Text(
                                text = email,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            // Admin-only Company & Team Management Card + Gemini AI API Key Card; Crew sees clean read-only workspace badge
            if (syncState.isAdmin) {
                CompanyTeamCard(
                    syncState = syncState,
                    onCopyInviteCode = onCopyInviteCode,
                    onRegenerateInviteCode = onRegenerateInviteCode,
                    onUpdateMemberRole = onUpdateMemberRole,
                    onRemoveMember = onRemoveMember
                )
                GeminiApiKeyCard(
                    keyState = syncState.customGeminiKey,
                    onSaveKey = onSaveCustomGeminiKey,
                    onTestKey = onTestCustomGeminiKey,
                    onClearKey = onClearCustomGeminiKey
                )
            } else {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("crew_workspace_summary_card")
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Business,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                                Text(
                                    text = syncState.companyName.ifBlank { "Company Workspace" },
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Surface(
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                shape = RoundedCornerShape(999.dp),
                                modifier = Modifier.testTag("current_user_role_badge")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Person,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text(
                                        text = stringResource(R.string.role_crew_member),
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                        color = MaterialTheme.colorScheme.onSecondaryContainer
                                    )
                                }
                            }
                        }
                        Text(
                            text = "Field access enabled: view job scopes, schedules, and weather; upload Before/During/After photos; log field notes; and submit Change Order requests for Admin approval.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Live Cloud Sync status card
            val (statusBg, statusFg, statusLabel) = when (syncState.status) {
                CloudSyncStatus.SYNCED -> Triple(
                    MaterialTheme.colorScheme.tertiaryContainer,
                    MaterialTheme.colorScheme.onTertiaryContainer,
                    syncState.lastSyncedAtMs?.let { "Company Synced • ${timeFormatter.format(Date(it))}" }
                        ?: "Company Synced"
                )
                CloudSyncStatus.SYNCING, CloudSyncStatus.INITIALIZING -> Triple(
                    MaterialTheme.colorScheme.primaryContainer,
                    MaterialTheme.colorScheme.onPrimaryContainer,
                    "Syncing company workspace…"
                )
                CloudSyncStatus.OFFLINE -> Triple(
                    MaterialTheme.colorScheme.secondaryContainer,
                    MaterialTheme.colorScheme.onSecondaryContainer,
                    "Offline — Saved Locally"
                )
                CloudSyncStatus.ERROR -> Triple(
                    MaterialTheme.colorScheme.errorContainer,
                    MaterialTheme.colorScheme.onErrorContainer,
                    "Cloud Sync Attention Needed"
                )
            }

            Surface(
                shape = RoundedCornerShape(16.dp),
                color = statusBg,
                border = BorderStroke(1.dp, statusFg.copy(alpha = 0.2f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("cloud_sync_status_card")
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (syncState.status == CloudSyncStatus.SYNCING || syncState.status == CloudSyncStatus.INITIALIZING) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                color = statusFg,
                                strokeWidth = 2.dp
                            )
                        } else {
                            val icon = when (syncState.status) {
                                CloudSyncStatus.SYNCED -> Icons.Default.CloudDone
                                CloudSyncStatus.OFFLINE -> Icons.Default.CloudOff
                                CloudSyncStatus.ERROR -> Icons.Default.ErrorOutline
                                CloudSyncStatus.INITIALIZING, CloudSyncStatus.SYNCING -> Icons.Default.CloudSync
                            }
                            Icon(
                                imageVector = icon,
                                contentDescription = null,
                                tint = statusFg,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Text(
                            text = statusLabel,
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = statusFg
                        )
                    }

                    if (!syncState.errorMessage.isNullOrBlank()) {
                        Text(
                            text = syncState.errorMessage,
                            style = MaterialTheme.typography.bodySmall,
                            color = statusFg
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        SyncCountPill("Company Jobs", syncState.syncedEstimatesCount, statusFg)
                        SyncCountPill("Clients", syncState.syncedClientsCount, statusFg)
                        SyncCountPill("Price Book", syncState.syncedPriceBookCount, statusFg)
                        SyncCountPill("Templates", syncState.syncedTemplatesCount, statusFg)
                    }

                    HorizontalDivider(color = statusFg.copy(alpha = 0.16f))

                    Text(
                        text = if (syncState.isAdmin) {
                            "Jobs, clients, proposals, private P&L & Price Book sync in real time inside ${syncState.companyName.ifBlank { "your company" }} • Batch refreshes today: ${syncState.dailyBatchRefreshUsed}/${syncState.dailyBatchRefreshLimit}"
                        } else {
                            "Jobs, clients, proposals & Price Book sync in real time inside ${syncState.companyName.ifBlank { "your company" }} • Batch refreshes today: ${syncState.dailyBatchRefreshUsed}/${syncState.dailyBatchRefreshLimit}"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = statusFg.copy(alpha = 0.88f)
                    )
                }
            }

            HorizontalDivider()

            // App Check debug token (debug builds only): lets the owner approve this phone for the built-in AI
            val ctx = LocalContext.current
            val appCheckToken = remember { com.example.data.appCheckDebugToken(ctx) }
            if (appCheckToken != null && syncState.isAdmin) {
                val clipboard = LocalClipboardManager.current
                var tokenCopied by remember { mutableStateOf(false) }
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("appcheck_debug_token_card")
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "AI access for this phone",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "If AI features say \"App Check token is invalid\", copy this token and add it in " +
                                "Firebase Console → App Check → Apps → ⋮ → Manage debug tokens. Do it once per phone.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = appCheckToken,
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        OutlinedButton(
                            onClick = {
                                clipboard.setText(AnnotatedString(appCheckToken))
                                tokenCopied = true
                            },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("appcheck_copy_token_button")
                        ) {
                            Text(if (tokenCopied) "Copied ✓" else "Copy token")
                        }
                    }
                }
            }

            LocalAiSettingsCard()

            // Every job in one file: owners and admins only
            if (onGenerateTrainingNotes != null && syncState.isAdmin) {
                TrainingNotesExportCard(onGenerate = onGenerateTrainingNotes)
            }

            // Device display setting: high-contrast colors for reading in direct sunlight
            val outdoorMode = LocalOutdoorMode.current
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .toggleable(
                        value = outdoorMode.enabled,
                        role = Role.Switch,
                        onValueChange = { outdoorMode.setEnabled(it) }
                    )
                    .heightIn(min = 56.dp)
                    .testTag("outdoor_mode_toggle"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.WbSunny,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Outdoor mode",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = "High-contrast colors for bright sunlight. Saved on this device.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(checked = outdoorMode.enabled, onCheckedChange = null)
            }

            HorizontalDivider()

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedButton(
                    onClick = onSyncNow,
                    enabled = syncState.status != CloudSyncStatus.SYNCING && syncState.status != CloudSyncStatus.INITIALIZING,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("sync_now_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Refresh,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.account_sync_now))
                }

                Button(
                    onClick = {
                        onDismiss()
                        onSignOut()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("sign_out_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.Logout,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.account_sign_out))
                }
            }
        }
    }
}

@Composable
private fun SyncCountPill(
    label: String,
    count: Int,
    color: androidx.compose.ui.graphics.Color
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = count.toString(),
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
            color = color
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = color.copy(alpha = 0.85f)
        )
    }
}
