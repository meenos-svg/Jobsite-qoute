package com.example.ui

import android.app.Activity
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddCircleOutline
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.EstimateCalculator
import com.example.domain.PendingScopeModification
import com.example.ui.theme.MonoNumberSmall
import com.example.data.EstimateLineItemEntity
import com.example.domain.DuplicateLineItemChecker
import androidx.compose.runtime.remember
import java.util.Locale
import kotlin.math.abs

private fun additionWarnings(pending: PendingScopeModification?, existingLines: List<EstimateLineItemEntity>): Map<Int, String> =
    DuplicateLineItemChecker.incomingWarnings(
        incoming = pending?.additions.orEmpty().map {
            DuplicateLineItemChecker.Candidate(it.itemName, it.unit, it.category, it.matchedSkuCode)
        },
        existing = existingLines.filter { it.estimateId == pending?.estimateId }.map { DuplicateLineItemChecker.Candidate(it) }
    )

@Composable
fun AiScopeModifierCard(
    estimateId: Long?,
    scopeModifyAiState: AiTaskState,
    pendingModification: PendingScopeModification?,
    onRequestModification: (String) -> Unit,
    onApplyModification: () -> Unit,
    onCancelModification: () -> Unit,
    onDismissError: () -> Unit,
    onNotify: (String) -> Unit,
    modifier: Modifier = Modifier,
    existingLines: List<EstimateLineItemEntity> = emptyList()
) {
    val duplicateWarnings = remember(pendingModification, existingLines) { additionWarnings(pendingModification, existingLines) }
    var instruction by rememberSaveable(estimateId) { mutableStateOf("") }
    val isUpdating = scopeModifyAiState is AiTaskState.Loading

    val speechLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val spoken = result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
                ?.trim()
                .orEmpty()
            if (spoken.isNotBlank()) {
                instruction = if (instruction.isBlank()) spoken else "${instruction.trim()} $spoken"
            }
        }
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shape = MaterialTheme.shapes.large,
        modifier = modifier
            .fillMaxWidth()
            .testTag("ai_scope_modifier_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.AutoAwesome,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.scope_modifier_title),
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        InfoTip(HelpTopics.AiScopeModifier)
                    }
                    Text(
                        text = stringResource(R.string.scope_modifier_subtitle),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Compact input bar + Mic + Update Scope button
            OutlinedTextField(
                value = instruction,
                onValueChange = { instruction = it },
                placeholder = {
                    Text(
                        text = stringResource(R.string.scope_modifier_hint),
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                enabled = !isUpdating,
                minLines = 1,
                maxLines = 3,
                trailingIcon = {
                    if (instruction.isNotEmpty() && !isUpdating) {
                        IconButton(onClick = { instruction = "" }) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Clear instruction",
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("ai_scope_modifier_input")
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilledTonalIconButton(
                    onClick = {
                        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                            putExtra(
                                RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                            )
                            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
                            putExtra(
                                RecognizerIntent.EXTRA_PROMPT,
                                "Dictate items to add or quantity adjustments"
                            )
                        }
                        runCatching {
                            speechLauncher.launch(intent)
                        }.onFailure {
                            onNotify("Voice dictation is unavailable on this device. Type your update instead.")
                        }
                    },
                    enabled = !isUpdating,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("ai_scope_modifier_mic_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Mic,
                        contentDescription = stringResource(R.string.scope_modifier_mic_cd)
                    )
                }

                Button(
                    onClick = { onRequestModification(instruction) },
                    enabled = !isUpdating && instruction.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    ),
                    shape = MaterialTheme.shapes.medium,
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("ai_scope_modifier_submit_button")
                ) {
                    if (isUpdating) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.scope_modifier_updating),
                            fontWeight = FontWeight.Bold
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.AutoAwesome,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.scope_modifier_update_cta),
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            // Live progress while the AI works
            (scopeModifyAiState as? AiTaskState.Loading)?.let { loading ->
                AiProgressPanel(
                    label = "AI is updating the quote",
                    state = loading,
                    expectedSeconds = com.example.domain.AiProgress.QUOTE_CHECK_SECONDS
                )
            }

            // Inline Error Banner
            AnimatedVisibility(visible = scopeModifyAiState is AiTaskState.Error) {
                val errMsg = (scopeModifyAiState as? AiTaskState.Error)?.message.orEmpty()
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.ErrorOutline,
                            contentDescription = "Scope modifier error",
                            tint = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = errMsg,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = onDismissError,
                            modifier = Modifier.size(36.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Dismiss error",
                                tint = MaterialTheme.colorScheme.onErrorContainer,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }

            // Inline Diff Preview Card (Apply / Cancel before mutating quote)
            AnimatedVisibility(visible = pendingModification != null) {
                pendingModification?.let { preview ->
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("ai_scope_modifier_preview_card")
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${stringResource(R.string.scope_modifier_preview_title)} (${preview.totalChangesCount})",
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "Non-destructive",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.tertiary
                                )
                            }

                            if (preview.assistantNote.isNotBlank()) {
                                Text(
                                    text = preview.assistantNote,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }

                            // New Items to Add
                            if (preview.additions.isNotEmpty()) {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.AddCircleOutline,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.tertiary,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Text(
                                            text = "${stringResource(R.string.scope_modifier_preview_additions)} (${preview.additions.size})",
                                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                            color = MaterialTheme.colorScheme.tertiary
                                        )
                                    }

                                    preview.additions.forEachIndexed { index, add ->
                                        Surface(
                                            color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.55f),
                                            shape = MaterialTheme.shapes.small,
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Column(
                                                    modifier = Modifier.weight(1f),
                                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                                ) {
                                                    Text(
                                                        text = "+ ${formatDeltaNum(add.qty)} ${add.unit} • ${add.itemName}",
                                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                                        color = MaterialTheme.colorScheme.onTertiaryContainer
                                                    )
                                                    val skuLabel = add.matchedSkuCode
                                                        ?.takeIf { it.isNotBlank() }
                                                        ?.let { "Matched SKU #$it" }
                                                        ?: "Unmatched • Set price inline"
                                                    Text(
                                                        text = "${add.category} • $skuLabel",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.onTertiaryContainer.copy(alpha = 0.85f)
                                                    )
                                                    duplicateWarnings[index]?.let {
                                                        Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                                                    }
                                                }
                                                Spacer(Modifier.width(8.dp))
                                                Text(
                                                    text = if (add.unitMaterialCost > 0.0) {
                                                        "${EstimateCalculator.formatCurrency(add.unitMaterialCost)}/${add.unit}"
                                                    } else {
                                                        "$0.00"
                                                    },
                                                    style = MonoNumberSmall.copy(fontWeight = FontWeight.Bold),
                                                    color = MaterialTheme.colorScheme.onTertiaryContainer
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            // Quantity & Labor Adjustments
                            if (preview.updates.isNotEmpty()) {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Tune,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Text(
                                            text = "${stringResource(R.string.scope_modifier_preview_updates)} (${preview.updates.size})",
                                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                            color = MaterialTheme.colorScheme.primary
                                        )
                                    }

                                    preview.updates.forEach { upd ->
                                        Surface(
                                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f),
                                            shape = MaterialTheme.shapes.small,
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Column(
                                                    modifier = Modifier.weight(1f),
                                                    verticalArrangement = Arrangement.spacedBy(2.dp)
                                                ) {
                                                    Text(
                                                        text = upd.itemName,
                                                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                                        color = MaterialTheme.colorScheme.onPrimaryContainer
                                                    )
                                                    val laborChanged = abs(upd.newLaborHours - upd.oldLaborHours) > 0.01
                                                    val subtext = buildString {
                                                        if (upd.reason.isNotBlank()) append(upd.reason)
                                                        if (laborChanged) {
                                                            if (isNotEmpty()) append(" • ")
                                                            append("Labor ${formatDeltaNum(upd.oldLaborHours)} → ${formatDeltaNum(upd.newLaborHours)} hrs")
                                                        }
                                                    }
                                                    if (subtext.isNotBlank()) {
                                                        Text(
                                                            text = subtext,
                                                            style = MaterialTheme.typography.labelSmall,
                                                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                                                        )
                                                    }
                                                }
                                                Spacer(Modifier.width(8.dp))
                                                Text(
                                                    text = "${formatDeltaNum(upd.oldQty)} → ${formatDeltaNum(upd.newQty)} ${upd.unit}",
                                                    style = MonoNumberSmall.copy(fontWeight = FontWeight.Bold),
                                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = onCancelModification,
                                    shape = MaterialTheme.shapes.medium,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("ai_scope_modifier_cancel_button")
                                ) {
                                    Text(stringResource(R.string.scope_modifier_preview_cancel))
                                }
                                Button(
                                    onClick = {
                                        onApplyModification()
                                        instruction = ""
                                    },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = MaterialTheme.colorScheme.primary,
                                        contentColor = MaterialTheme.colorScheme.onPrimary
                                    ),
                                    shape = MaterialTheme.shapes.medium,
                                    modifier = Modifier
                                        .weight(1.3f)
                                        .height(48.dp)
                                        .testTag("ai_scope_modifier_apply_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Check,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = stringResource(R.string.scope_modifier_preview_apply),
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun formatDeltaNum(value: Double): String {
    return if (value % 1.0 == 0.0) {
        value.toLong().toString()
    } else {
        String.format(Locale.US, "%.2f", value).trimEnd('0').trimEnd('.')
    }
}

/**
 * "Refine quote with AI" window: shows progress, then every proposed addition and quantity change
 * (plus the AI's notes about lines that may not be needed). Apply also rewrites the client scope.
 */
@Composable
fun RefineQuoteDialog(
    aiState: AiTaskState,
    pending: PendingScopeModification?,
    onApply: () -> Unit,
    onCancel: () -> Unit,
    scopeWriterState: AiTaskState = AiTaskState.Idle,
    existingLines: List<EstimateLineItemEntity> = emptyList()
) {
    val duplicateWarnings = remember(pending, existingLines) { additionWarnings(pending, existingLines) }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = { if (aiState !is AiTaskState.Loading) onCancel() },
        title = { Text("Refine quote with AI") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // The client scope is rewritten at the same time; show its progress too
                (scopeWriterState as? AiTaskState.Loading)?.let { writing ->
                    AiProgressPanel(
                        label = "Rewording client scope",
                        state = writing,
                        expectedSeconds = com.example.domain.AiProgress.SCOPE_WRITER_SECONDS
                    )
                }
                when {
                    aiState is AiTaskState.Loading -> {
                        AiProgressPanel(
                            label = "Checking quote",
                            state = aiState,
                            expectedSeconds = com.example.domain.AiProgress.QUOTE_CHECK_SECONDS
                        )
                        Text(
                            "Compares your lines with scope notes, site notes, voice memos, walkthrough notes, crew work logs and photo captions.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    aiState is AiTaskState.Error -> Text(aiState.message, color = MaterialTheme.colorScheme.error)
                    pending == null -> Text(
                        "Looks complete — nothing to add or change. Your client scope was reworded from your notes.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    else -> {
                        if (pending.additions.isNotEmpty()) {
                            Text("Add (${pending.additions.size})", style = MaterialTheme.typography.titleSmall)
                            pending.additions.forEachIndexed { index, a ->
                                Text(
                                    "+ ${a.itemName} — ${formatDeltaNum(a.qty)} ${a.unit}" +
                                        (if (a.unitMaterialCost > 0.0) " @ ${EstimateCalculator.formatCurrency(a.unitMaterialCost)}" else "") +
                                        (if (a.laborHours > 0.0) " • ${formatDeltaNum(a.laborHours)} labor hrs" else ""),
                                    style = MaterialTheme.typography.bodySmall
                                )
                                duplicateWarnings[index]?.let {
                                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                                }
                            }
                        }
                        if (pending.updates.isNotEmpty()) {
                            Text("Change (${pending.updates.size})", style = MaterialTheme.typography.titleSmall)
                            pending.updates.forEach { u ->
                                Text(
                                    "• ${u.itemName}: ${formatDeltaNum(u.oldQty)} → ${formatDeltaNum(u.newQty)} ${u.unit}" +
                                        (if (u.reason.isNotBlank()) " (${u.reason})" else ""),
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                        if (pending.assistantNote.isNotBlank()) {
                            Text("AI notes (check these yourself)", style = MaterialTheme.typography.titleSmall)
                            Text(pending.assistantNote, style = MaterialTheme.typography.bodySmall)
                        }
                        Text(
                            "Applying adds/changes these lines and keeps everything else. Nothing is deleted. (Your client scope was already reworded from your notes — line items are never listed in it.)",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        },
        confirmButton = {
            if (pending != null && aiState !is AiTaskState.Loading) {
                androidx.compose.material3.TextButton(onClick = onApply) { Text("Apply changes") }
            }
        },
        dismissButton = {
            if (aiState !is AiTaskState.Loading) {
                androidx.compose.material3.TextButton(onClick = onCancel) { Text(if (pending != null) "Cancel" else "Close") }
            }
        }
    )
}
