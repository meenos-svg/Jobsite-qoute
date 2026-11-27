package com.example.ui

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.CloudCompanyPrivateAiConfig
import com.example.data.CustomGeminiKeyUiState
import com.example.data.validateCustomGeminiApiKey
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Reusable Admin-only Material 3 card for managing a Custom Gemini API Key (BYOK).
 * Rendered inside both the "Company, Team & Sync" bottom sheet and Wrench -> Business Info & Settings
 * strictly when `syncState.isAdmin` is true.
 */
@Composable
fun GeminiApiKeyCard(
    keyState: CustomGeminiKeyUiState,
    onSaveKey: (String) -> Unit,
    onTestKey: (String) -> Unit,
    onClearKey: () -> Unit,
    modifier: Modifier = Modifier
) {
    val focusManager = LocalFocusManager.current
    var draftKey by rememberSaveable { mutableStateOf("") }
    var isKeyVisible by remember { mutableStateOf(false) }
    var wasSaving by remember { mutableStateOf(false) }

    val timeFormatter = remember { SimpleDateFormat("MMM d, h:mm a", Locale.getDefault()) }

    // Clear the local masked input buffer after a save succeeds so raw keys don't linger on screen
    LaunchedEffect(keyState.isSaving, keyState.maskedKey, keyState.hasCustomKey) {
        if (wasSaving && !keyState.isSaving && keyState.hasCustomKey) {
            draftKey = ""
            isKeyVisible = false
        }
        wasSaving = keyState.isSaving
    }

    val trimmedDraft = draftKey.trim()
    val draftValidationError = remember(trimmedDraft) {
        if (trimmedDraft.isEmpty()) null
        else validateCustomGeminiApiKey(trimmedDraft).exceptionOrNull()?.message
    }

    val canSave = trimmedDraft.isNotEmpty() && draftValidationError == null && !keyState.isBusy
    val canTest = !keyState.isBusy && (trimmedDraft.isEmpty() || draftValidationError == null)
    val canClear = keyState.hasCustomKey && !keyState.isBusy

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier
            .fillMaxWidth()
            .testTag("gemini_api_key_card")
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header row with title + live status pill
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
                        imageVector = Icons.Default.Key,
                        contentDescription = stringResource(R.string.business_settings_gemini_key_cd),
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.gemini_byok_title),
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        InfoTip(HelpTopics.GeminiKey)
                    }
                }

                Spacer(Modifier.width(8.dp))

                // Live status pill: Custom Key (••••XXXX) vs Built-in Default Key
                val pillBg = if (keyState.hasCustomKey) {
                    MaterialTheme.colorScheme.tertiaryContainer
                } else {
                    MaterialTheme.colorScheme.secondaryContainer
                }
                val pillFg = if (keyState.hasCustomKey) {
                    MaterialTheme.colorScheme.onTertiaryContainer
                } else {
                    MaterialTheme.colorScheme.onSecondaryContainer
                }
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = pillBg,
                    modifier = Modifier.testTag("gemini_api_key_status_pill")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = if (keyState.hasCustomKey) Icons.Default.VerifiedUser else Icons.Default.CloudDone,
                            contentDescription = null,
                            tint = pillFg,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = if (keyState.hasCustomKey) {
                                stringResource(R.string.gemini_byok_status_custom, keyState.maskedKey)
                            } else {
                                stringResource(R.string.gemini_byok_status_default)
                            },
                            style = MaterialTheme.typography.labelSmall.copy(
                                fontWeight = FontWeight.Bold,
                                fontFamily = if (keyState.hasCustomKey) FontFamily.Monospace else FontFamily.Default
                            ),
                            color = pillFg,
                            maxLines = 1
                        )
                    }
                }
            }

            Text(
                text = stringResource(R.string.gemini_byok_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            // Masked API key input field with show/hide eye toggle
            OutlinedTextField(
                value = draftKey,
                onValueChange = { draftKey = it },
                enabled = !keyState.isBusy,
                singleLine = true,
                label = { Text(stringResource(R.string.gemini_byok_input_label)) },
                placeholder = {
                    Text(
                        text = if (keyState.hasCustomKey) {
                            stringResource(R.string.gemini_byok_input_placeholder_saved, keyState.maskedKey)
                        } else {
                            stringResource(R.string.gemini_byok_input_placeholder)
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                visualTransformation = if (isKeyVisible) {
                    VisualTransformation.None
                } else {
                    PasswordVisualTransformation()
                },
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Password,
                    autoCorrectEnabled = false,
                    imeAction = ImeAction.Done
                ),
                keyboardActions = KeyboardActions(
                    onDone = {
                        focusManager.clearFocus()
                        if (canSave) onSaveKey(trimmedDraft)
                    }
                ),
                isError = draftValidationError != null,
                supportingText = if (draftValidationError != null) {
                    {
                        Text(
                            text = draftValidationError,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                } else {
                    null
                },
                trailingIcon = {
                    IconButton(
                        onClick = { isKeyVisible = !isKeyVisible },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("gemini_api_key_visibility_toggle")
                    ) {
                        Icon(
                            imageVector = if (isKeyVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                            contentDescription = stringResource(
                                if (isKeyVisible) R.string.gemini_byok_toggle_hide_cd
                                else R.string.gemini_byok_toggle_show_cd
                            )
                        )
                    }
                },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("gemini_api_key_input")
            )

            // Primary action buttons: Save Key & Test Key
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = {
                        focusManager.clearFocus()
                        onSaveKey(trimmedDraft)
                    },
                    enabled = canSave,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("gemini_api_key_save_button")
                ) {
                    if (keyState.isSaving) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.Save,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.gemini_byok_save_button),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                OutlinedButton(
                    onClick = {
                        focusManager.clearFocus()
                        onTestKey(trimmedDraft)
                    },
                    enabled = canTest,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("gemini_api_key_test_button")
                ) {
                    if (keyState.isTesting) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.PlayArrow,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.gemini_byok_test_button),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Clear / Use Default button
            OutlinedButton(
                onClick = {
                    focusManager.clearFocus()
                    draftKey = ""
                    isKeyVisible = false
                    onClearKey()
                },
                enabled = canClear,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.outlinedButtonColors(
                    contentColor = if (canClear) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                ),
                border = BorderStroke(
                    width = 1.dp,
                    color = if (canClear) MaterialTheme.colorScheme.error.copy(alpha = 0.55f)
                    else MaterialTheme.colorScheme.outlineVariant
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("gemini_api_key_clear_button")
            ) {
                if (keyState.isClearing) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.error
                    )
                } else {
                    Icon(
                        imageVector = Icons.Default.DeleteOutline,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Spacer(Modifier.width(6.dp))
                Text(text = stringResource(R.string.gemini_byok_clear_button))
            }

            // Last Test Result display (selectable so exact Google error details can be copied)
            if (keyState.lastTestMessage.isNotBlank()) {
                val isConnected = keyState.lastTestStatus == CloudCompanyPrivateAiConfig.TEST_STATUS_CONNECTED
                val resBg = if (isConnected) {
                    MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.72f)
                } else {
                    MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.78f)
                }
                val resFg = if (isConnected) {
                    MaterialTheme.colorScheme.onTertiaryContainer
                } else {
                    MaterialTheme.colorScheme.onErrorContainer
                }
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = resBg,
                    border = BorderStroke(1.dp, resFg.copy(alpha = 0.25f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("gemini_api_key_test_result")
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Icon(
                            imageVector = if (isConnected) Icons.Default.CheckCircle else Icons.Default.ErrorOutline,
                            contentDescription = stringResource(R.string.gemini_byok_last_test_label),
                            tint = resFg,
                            modifier = Modifier
                                .padding(top = 2.dp)
                                .size(18.dp)
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            SelectionContainer {
                                Text(
                                    text = keyState.lastTestMessage,
                                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = resFg
                                )
                            }
                            if (keyState.lastTestedAtMs > 0L) {
                                Text(
                                    text = "Last tested • ${timeFormatter.format(Date(keyState.lastTestedAtMs))}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = resFg.copy(alpha = 0.8f)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
