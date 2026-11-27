package com.example.ui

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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Business
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PersonRemove
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.CloudCompanyMember
import com.example.data.CloudSyncUiState
import com.example.data.CompanyRoles
import com.example.ui.theme.MonoNumberLarge
import com.example.ui.theme.MonoNumberSmall
import kotlinx.coroutines.delay

@Composable
fun CompanyTeamCard(
    syncState: CloudSyncUiState,
    onCopyInviteCode: (String) -> Unit,
    onRegenerateInviteCode: () -> Unit,
    onUpdateMemberRole: (CloudCompanyMember, String) -> Unit,
    onRemoveMember: (CloudCompanyMember) -> Unit,
    modifier: Modifier = Modifier
) {
    val clipboardManager = LocalClipboardManager.current
    var recentlyCopied by remember { mutableStateOf(false) }
    var showRegenerateConfirm by remember { mutableStateOf(false) }
    var memberPendingRemoval by remember { mutableStateOf<CloudCompanyMember?>(null) }
    var memberPendingRoleChange by remember { mutableStateOf<Pair<CloudCompanyMember, String>?>(null) }

    LaunchedEffect(recentlyCopied) {
        if (recentlyCopied) {
            delay(2000L)
            recentlyCopied = false
        }
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shape = MaterialTheme.shapes.large,
        modifier = modifier
            .fillMaxWidth()
            .testTag("company_team_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Card Header with Company Name & Current User's Role Badge (Admin vs Crew Member)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(38.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.primaryContainer)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Business,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Column {
                        Row(
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(R.string.company_team_title),
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            InfoTip(HelpTopics.CompanyTeam)
                        }
                        Text(
                            text = syncState.companyName.ifBlank { "Company Workspace" },
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.testTag("company_team_name")
                        )
                    }
                }

                // Current user role badge
                Surface(
                    color = if (syncState.isAdmin) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.secondaryContainer
                    },
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier.testTag("current_user_role_badge")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = if (syncState.isAdmin) Icons.Default.AdminPanelSettings else Icons.Default.Person,
                            contentDescription = null,
                            tint = if (syncState.isAdmin) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSecondaryContainer
                            },
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = if (syncState.isAdmin) {
                                stringResource(R.string.role_admin)
                            } else {
                                stringResource(R.string.role_crew_member)
                            },
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = if (syncState.isAdmin) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSecondaryContainer
                            }
                        )
                    }
                }
            }

            // Admin-Only 6-Character Invite Code Banner (Hidden from Crew Members)
            if (syncState.isAdmin) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("admin_invite_code_section")
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.company_invite_code_heading),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = syncState.inviteCode.ifBlank { "------" },
                                    style = MonoNumberLarge.copy(
                                        fontWeight = FontWeight.ExtraBold,
                                        letterSpacing = 3.sp
                                    ),
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.testTag("company_invite_code_value")
                                )
                            }

                            FilledTonalButton(
                                onClick = {
                                    val code = syncState.inviteCode
                                    if (code.isNotBlank()) {
                                        clipboardManager.setText(AnnotatedString(code))
                                        recentlyCopied = true
                                        onCopyInviteCode(code)
                                    }
                                },
                                enabled = syncState.inviteCode.isNotBlank(),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier
                                    .height(48.dp)
                                    .testTag("copy_invite_code_button")
                            ) {
                                Icon(
                                    imageVector = if (recentlyCopied) Icons.Default.Check else Icons.Default.ContentCopy,
                                    contentDescription = "Copy invite code",
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(if (recentlyCopied) "Copied" else "Copy")
                            }
                        }

                        Text(
                            text = "Share this 6-character code with crew members so they can join your company workspace after signing in with Google.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        OutlinedButton(
                            onClick = { showRegenerateConfirm = true },
                            enabled = !syncState.isTeamActionInProgress,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("regenerate_invite_code_button")
                        ) {
                            if (syncState.isTeamActionInProgress) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp
                                )
                                Spacer(Modifier.width(8.dp))
                                Text("Updating…")
                            } else {
                                Icon(
                                    imageVector = Icons.Default.Refresh,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.company_regenerate_code))
                            }
                        }
                    }
                }
            }

            // Linked Team Members List
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Groups,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "Team Members (${syncState.teamMembers.size})",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                    )
                }
                Text(
                    text = "Quota: ${syncState.dailyBatchRefreshUsed}/${syncState.dailyBatchRefreshLimit}/day",
                    style = MonoNumberSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (syncState.teamMembers.isEmpty()) {
                Text(
                    text = "Loading linked team members…",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    syncState.teamMembers.forEachIndexed { index, member ->
                        val isSelf = member.userId == syncState.currentUserId
                        val isOwner = syncState.companyOwnerUid.isNotBlank() && member.userId == syncState.companyOwnerUid
                        val canManageMember = syncState.isAdmin && !isSelf && !isOwner

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("team_member_row_${member.userId}"),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                val initials = remember(member.displayName, member.email) {
                                    val src = member.displayName.trim().ifBlank { member.email.substringBefore("@") }
                                    val parts = src.split(Regex("\\s+")).filter { it.isNotEmpty() }
                                    when {
                                        parts.isEmpty() -> "TM"
                                        parts.size == 1 -> parts[0].take(2).uppercase()
                                        else -> "${parts.first().first()}${parts.last().first()}".uppercase()
                                    }
                                }
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .size(36.dp)
                                        .clip(CircleShape)
                                        .background(
                                            if (member.isAdmin) MaterialTheme.colorScheme.primary
                                            else MaterialTheme.colorScheme.secondaryContainer
                                        )
                                ) {
                                    Text(
                                        text = initials,
                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                        color = if (member.isAdmin) MaterialTheme.colorScheme.onPrimary
                                        else MaterialTheme.colorScheme.onSecondaryContainer
                                    )
                                }

                                Column(modifier = Modifier.weight(1f)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = member.displayName.ifBlank { member.email.substringBefore("@").ifBlank { "Team Member" } },
                                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false)
                                        )
                                        if (isSelf) {
                                            Text(
                                                text = "(You)",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                    }
                                    if (member.email.isNotBlank()) {
                                        Text(
                                            text = member.email,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }

                                Surface(
                                    color = if (member.isAdmin) {
                                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.75f)
                                    } else {
                                        MaterialTheme.colorScheme.surfaceVariant
                                    },
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Text(
                                        text = when {
                                            isOwner -> "Owner • Admin"
                                            member.isAdmin -> stringResource(R.string.role_admin)
                                            else -> stringResource(R.string.role_crew_member)
                                        },
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = if (member.isAdmin) {
                                            MaterialTheme.colorScheme.onPrimaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        },
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                    )
                                }
                            }

                            // Admin-Only Member Controls: Promote/Demote Role + Remove Member
                            if (canManageMember) {
                                val targetRole = if (member.isAdmin) CompanyRoles.MEMBER else CompanyRoles.ADMIN
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(start = 46.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    OutlinedButton(
                                        onClick = { memberPendingRoleChange = member to targetRole },
                                        enabled = !syncState.isTeamActionInProgress,
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                            .testTag("toggle_role_button_${member.userId}")
                                    ) {
                                        Icon(
                                            imageVector = if (member.isAdmin) Icons.Default.ArrowDownward else Icons.Default.ArrowUpward,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(Modifier.width(4.dp))
                                        Text(
                                            text = if (member.isAdmin) {
                                                stringResource(R.string.company_demote_member)
                                            } else {
                                                stringResource(R.string.company_promote_admin)
                                            },
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            style = MaterialTheme.typography.labelMedium
                                        )
                                    }

                                    IconButton(
                                        onClick = { memberPendingRemoval = member },
                                        enabled = !syncState.isTeamActionInProgress,
                                        modifier = Modifier
                                            .size(48.dp)
                                            .testTag("remove_member_button_${member.userId}")
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.PersonRemove,
                                            contentDescription = "Remove ${member.displayName.ifBlank { member.email }}",
                                            tint = MaterialTheme.colorScheme.error
                                        )
                                    }
                                }
                            }
                        }

                        if (index < syncState.teamMembers.lastIndex) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                        }
                    }
                }
            }
        }
    }

    if (showRegenerateConfirm) {
        AlertDialog(
            onDismissRequest = { showRegenerateConfirm = false },
            title = { Text("Regenerate Invite Code?") },
            text = {
                Text(
                    "This immediately replaces the current 6-character code (${syncState.inviteCode}) with a new one. Existing team members stay linked, but anyone trying to join later will need the new code."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showRegenerateConfirm = false
                        onRegenerateInviteCode()
                    },
                    modifier = Modifier.testTag("confirm_regenerate_code_button")
                ) {
                    Text("Regenerate")
                }
            },
            dismissButton = {
                TextButton(onClick = { showRegenerateConfirm = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    memberPendingRoleChange?.let { (member, targetRole) ->
        val promoting = targetRole == CompanyRoles.ADMIN
        val memberLabel = member.displayName.ifBlank { member.email }
        AlertDialog(
            onDismissRequest = { memberPendingRoleChange = null },
            title = {
                Text(if (promoting) "Promote to Admin?" else "Demote to Crew Member?")
            },
            text = {
                Text(
                    if (promoting) {
                        "Promote $memberLabel to Admin? They will gain access to the P&L tab, company profit margins, markup settings, invite code, and team management."
                    } else {
                        "Change $memberLabel to Crew Member? Their P&L tab, margin/markup breakdowns, and invite code access will be hidden immediately."
                    }
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        memberPendingRoleChange = null
                        onUpdateMemberRole(member, targetRole)
                    },
                    modifier = Modifier.testTag("confirm_role_change_button")
                ) {
                    Text(if (promoting) "Promote" else "Demote")
                }
            },
            dismissButton = {
                TextButton(onClick = { memberPendingRoleChange = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    memberPendingRemoval?.let { member ->
        AlertDialog(
            onDismissRequest = { memberPendingRemoval = null },
            title = { Text("Remove Team Member?") },
            text = {
                Text(
                    "Remove ${member.displayName.ifBlank { member.email }} from ${syncState.companyName}? They will immediately lose access to this company's jobs, clients, and Price Book."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        val target = member
                        memberPendingRemoval = null
                        onRemoveMember(target)
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    modifier = Modifier.testTag("confirm_remove_member_button")
                ) {
                    Text("Remove")
                }
            },
            dismissButton = {
                TextButton(onClick = { memberPendingRemoval = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}
