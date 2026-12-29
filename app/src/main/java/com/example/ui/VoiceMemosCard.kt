package com.example.ui

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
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
import androidx.compose.material.icons.automirrored.filled.NoteAdd
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.R
import com.example.data.VoiceMemoEntity
import com.example.domain.VoiceMemoAudioController
import com.example.ui.theme.MonoNumberMedium
import com.example.ui.theme.MonoNumberSmall
import kotlinx.coroutines.delay
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun VoiceMemosCard(
    estimateId: Long?,
    memos: List<VoiceMemoEntity>,
    isOnline: Boolean,
    voiceMemoAiState: AiTaskState,
    transcribingMemoId: Long?,
    onCreateOutputFile: () -> File,
    onSaveRecording: (filePath: String, durationMs: Long) -> Unit,
    onRenameMemo: (memoId: Long, newTitle: String) -> Unit,
    onDeleteMemo: (VoiceMemoEntity) -> Unit,
    /** Only admins can delete memos; crew can record and play them. */
    canDelete: Boolean = true,
    onTranscribeMemo: (Long) -> Unit,
    onTranscribeAllPending: () -> Unit,
    onAddTranscriptToScope: (VoiceMemoEntity) -> Unit,
    onDismissError: () -> Unit,
    onNotify: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val audioController = remember(context) { VoiceMemoAudioController(context.applicationContext) }

    var isRecording by remember { mutableStateOf(false) }
    var recordingElapsedMs by remember { mutableLongStateOf(0L) }
    var liveAmplitude by remember { mutableFloatStateOf(0f) }

    var activePlaybackMemoId by remember { mutableStateOf<Long?>(null) }
    var isPlaybackActive by remember { mutableStateOf(false) }
    var playbackFraction by remember { mutableFloatStateOf(0f) }
    var playbackPosMs by remember { mutableLongStateOf(0L) }

    var renamingMemo by remember { mutableStateOf<VoiceMemoEntity?>(null) }

    val pendingCount = remember(memos) { memos.count { !it.isTranscribed } }
    val isTranscribingAny = voiceMemoAiState is AiTaskState.Loading

    fun beginRecording() {
        val outputFile = onCreateOutputFile()
        val result = audioController.startRecording(outputFile)
        if (result.isSuccess) {
            activePlaybackMemoId = null
            isPlaybackActive = false
            playbackFraction = 0f
            playbackPosMs = 0L
            recordingElapsedMs = 0L
            liveAmplitude = 0f
            isRecording = true
        } else {
            onNotify(
                result.exceptionOrNull()?.localizedMessage
                    ?: "Microphone unavailable on this device."
            )
        }
    }

    fun finishAndSaveRecording() {
        if (!isRecording) return
        val result = audioController.stopAndSaveRecording()
        isRecording = false
        recordingElapsedMs = 0L
        liveAmplitude = 0f
        result.onSuccess { recorded ->
            onSaveRecording(recorded.file.absolutePath, recorded.durationMs)
        }.onFailure { err ->
            onNotify(err.localizedMessage ?: "Recording was too short to save.")
        }
    }

    fun cancelActiveRecording() {
        audioController.cancelRecording()
        isRecording = false
        recordingElapsedMs = 0L
        liveAmplitude = 0f
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            beginRecording()
        } else {
            onNotify("Microphone permission denied. Allow microphone access to record voice memos.")
        }
    }

    fun requestRecordVoiceMemo() {
        val hasPermission = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        if (hasPermission) {
            beginRecording()
        } else {
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    // Poll live recording elapsed time & mic amplitude; auto-save at 3:00 cap
    LaunchedEffect(isRecording) {
        while (isRecording) {
            val elapsed = audioController.currentRecordingElapsedMs()
            recordingElapsedMs = elapsed
            liveAmplitude = audioController.pollNormalizedAmplitude()
            if (elapsed >= VoiceMemoAudioController.MAX_MEMO_DURATION_MS) {
                finishAndSaveRecording()
                break
            }
            delay(120L)
        }
    }

    // Poll active playback progress smoothly
    LaunchedEffect(isPlaybackActive, activePlaybackMemoId) {
        while (isPlaybackActive && activePlaybackMemoId != null) {
            val id = activePlaybackMemoId ?: break
            playbackFraction = audioController.playbackProgressFraction(id)
            playbackPosMs = audioController.playbackPositionMs(id)
            if (!audioController.isActivelyPlaying(id) && audioController.currentPlayingMemoId == null) {
                isPlaybackActive = false
                activePlaybackMemoId = null
                playbackFraction = 0f
                playbackPosMs = 0L
                break
            }
            delay(120L)
        }
    }

    // Stop playback / recording cleanly when switching estimates or leaving screen
    DisposableEffect(estimateId) {
        onDispose {
            // Scrolling away or leaving the screen keeps what was said so far
            if (isRecording) finishAndSaveRecording()
            audioController.release()
            isRecording = false
            isPlaybackActive = false
            activePlaybackMemoId = null
        }
    }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            width = if (isRecording || pendingCount > 0) 1.5.dp else 1.dp,
            color = when {
                isRecording -> MaterialTheme.colorScheme.error
                pendingCount > 0 -> MaterialTheme.colorScheme.primary
                else -> MaterialTheme.colorScheme.outlineVariant
            }
        ),
        shape = MaterialTheme.shapes.large,
        modifier = modifier
            .fillMaxWidth()
            .testTag("voice_memos_card")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Card Header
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
                        imageVector = Icons.Default.GraphicEq,
                        contentDescription = null,
                        tint = if (isRecording) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp)
                    )
                    Column {
                        Row(
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(R.string.voice_memos_title),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            InfoTip(HelpTopics.VoiceMemos)
                        }
                        Text(
                            text = if (memos.isEmpty()) {
                                stringResource(R.string.voice_memos_subtitle)
                            } else {
                                "${memos.size} saved • $pendingCount not written out yet"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                if (!isOnline) {
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.CloudOff,
                                contentDescription = "Offline audio capture available",
                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = "Offline OK",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                        }
                    }
                }
            }

            // Live Recording Panel or Record Button
            if (isRecording) {
                LiveRecordingPanel(
                    elapsedMs = recordingElapsedMs,
                    amplitude = liveAmplitude,
                    onCancel = { cancelActiveRecording() },
                    onStopAndSave = { finishAndSaveRecording() }
                )
            } else {
                FilledTonalButton(
                    onClick = { requestRecordVoiceMemo() },
                    enabled = estimateId != null,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("voice_memo_record_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Mic,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.voice_memos_record),
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }

            // AI Transcription Error Strip
            AnimatedVisibility(visible = voiceMemoAiState is AiTaskState.Error) {
                val msg = (voiceMemoAiState as? AiTaskState.Error)?.message.orEmpty()
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("voice_memo_error_banner")
                ) {
                    Row(
                        modifier = Modifier.padding(start = 12.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.ErrorOutline,
                            contentDescription = "Transcription error",
                            tint = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = onDismissError) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Dismiss error",
                                tint = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                    }
                }
            }

            // Active Batch Transcription Progress Banner
            AnimatedVisibility(visible = voiceMemoAiState is AiTaskState.Loading) {
                val msg = (voiceMemoAiState as? AiTaskState.Loading)?.statusMessage.orEmpty()
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                        color = MaterialTheme.colorScheme.primary
                    )
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
            }

            // Stored Voice Memos List
            if (memos.isEmpty()) {
                Text(
                    text = stringResource(R.string.voice_memos_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                if (pendingCount >= 2) {
                    OutlinedButton(
                        onClick = onTranscribeAllPending,
                        enabled = !isTranscribingAny && !isRecording,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("voice_memo_transcribe_all_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.AutoAwesome,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("${stringResource(R.string.voice_memos_transcribe_all)} ($pendingCount)")
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    memos.forEach { memo ->
                        val isThisPlaying = isPlaybackActive && activePlaybackMemoId == memo.id
                        val isThisSelectedForPlayback = activePlaybackMemoId == memo.id
                        val isThisTranscribing = isTranscribingAny && transcribingMemoId == memo.id

                        VoiceMemoRow(
                            memo = memo,
                            isPlaying = isThisPlaying,
                            playbackFraction = if (isThisSelectedForPlayback) playbackFraction else 0f,
                            playbackPositionMs = if (isThisSelectedForPlayback) playbackPosMs else 0L,
                            isTranscribing = isThisTranscribing,
                            anyTranscriptionRunning = isTranscribingAny,
                            isRecording = isRecording,
                            isOnline = isOnline,
                            onTogglePlay = {
                                val nowPlaying = audioController.togglePlayback(
                                    memoId = memo.id,
                                    filePath = memo.filePath,
                                    onCompletion = {
                                        isPlaybackActive = false
                                        activePlaybackMemoId = null
                                        playbackFraction = 0f
                                        playbackPosMs = 0L
                                    },
                                    onError = { errMsg ->
                                        isPlaybackActive = false
                                        activePlaybackMemoId = null
                                        onNotify(errMsg)
                                    }
                                )
                                activePlaybackMemoId = if (audioController.currentPlayingMemoId == memo.id) memo.id else null
                                isPlaybackActive = nowPlaying
                            },
                            onRename = { renamingMemo = memo },
                            canDelete = canDelete,
                            onDelete = {
                                if (activePlaybackMemoId == memo.id) {
                                    audioController.stopPlayback()
                                    activePlaybackMemoId = null
                                    isPlaybackActive = false
                                }
                                onDeleteMemo(memo)
                            },
                            onTranscribe = { onTranscribeMemo(memo.id) },
                            onAddToScope = { onAddTranscriptToScope(memo) }
                        )
                    }
                }
            }
        }
    }

    renamingMemo?.let { target ->
        var titleDraft by remember(target.id) { mutableStateOf(target.title) }
        AlertDialog(
            onDismissRequest = { renamingMemo = null },
            title = { Text("Rename Voice Memo") },
            text = {
                OutlinedTextField(
                    value = titleDraft,
                    onValueChange = { titleDraft = it },
                    label = { Text("Memo Label") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onRenameMemo(target.id, titleDraft)
                        renamingMemo = null
                    },
                    enabled = titleDraft.isNotBlank()
                ) {
                    Text(stringResource(R.string.action_save))
                }
            },
            dismissButton = {
                TextButton(onClick = { renamingMemo = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}

@Composable
private fun LiveRecordingPanel(
    elapsedMs: Long,
    amplitude: Float,
    onCancel: () -> Unit,
    onStopAndSave: () -> Unit
) {
    val pulseTransition = rememberInfiniteTransition(label = "rec_pulse")
    val pulseAlpha by pulseTransition.animateFloat(
        initialValue = 1f,
        targetValue = 0.25f,
        animationSpec = infiniteRepeatable(
            animation = tween(650),
            repeatMode = RepeatMode.Reverse
        ),
        label = "rec_dot_alpha"
    )

    Surface(
        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.5f)),
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("voice_memo_recording_panel")
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .alpha(pulseAlpha)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.error)
                    )
                    Text(
                        text = "Recording Onsite Memo…",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onErrorContainer
                    )
                }
                Text(
                    text = "${VoiceMemoAudioController.formatDuration(elapsedMs)} / ${VoiceMemoAudioController.formatDuration(VoiceMemoAudioController.MAX_MEMO_DURATION_MS)}",
                    style = MonoNumberMedium,
                    color = MaterialTheme.colorScheme.onErrorContainer
                )
            }

            // Live mic level bars
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(24.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val barMultipliers = listOf(0.45f, 0.7f, 0.9f, 0.6f, 1.0f, 0.8f, 0.95f, 0.65f, 0.85f, 0.55f, 0.75f, 0.4f)
                barMultipliers.forEach { factor ->
                    val barHeight = (4f + (amplitude * factor * 20f)).coerceIn(4f, 24f)
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(barHeight.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(MaterialTheme.colorScheme.error.copy(alpha = 0.85f))
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onCancel,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("voice_memo_cancel_record_button")
                ) {
                    Text(stringResource(R.string.action_cancel))
                }
                Button(
                    onClick = onStopAndSave,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    ),
                    modifier = Modifier
                        .weight(1.4f)
                        .height(48.dp)
                        .testTag("voice_memo_stop_save_button")
                ) {
                    Icon(
                        imageVector = Icons.Default.Stop,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.voice_memos_stop_save))
                }
            }
        }
    }
}

@Composable
private fun VoiceMemoRow(
    memo: VoiceMemoEntity,
    isPlaying: Boolean,
    playbackFraction: Float,
    playbackPositionMs: Long,
    isTranscribing: Boolean,
    anyTranscriptionRunning: Boolean,
    isRecording: Boolean,
    isOnline: Boolean,
    onTogglePlay: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    canDelete: Boolean = true,
    onTranscribe: () -> Unit,
    onAddToScope: () -> Unit
) {
    val dateLabel = remember(memo.createdAt) {
        SimpleDateFormat("MMM d, h:mm a", Locale.US).format(Date(memo.createdAt))
    }

    Surface(
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("voice_memo_item_${memo.id}")
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                FilledTonalIconButton(
                    onClick = onTogglePlay,
                    enabled = !isRecording,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("voice_memo_play_${memo.id}")
                ) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                        contentDescription = if (isPlaying) "Pause voice memo" else "Play voice memo"
                    )
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = memo.title,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = if (isPlaying || playbackPositionMs > 0L) {
                                "${VoiceMemoAudioController.formatDuration(playbackPositionMs)} / ${VoiceMemoAudioController.formatDuration(memo.durationMs)}"
                            } else {
                                VoiceMemoAudioController.formatDuration(memo.durationMs)
                            },
                            style = MonoNumberSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "• $dateLabel",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                IconButton(
                    onClick = onRename,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("voice_memo_rename_${memo.id}")
                ) {
                    Icon(
                        imageVector = Icons.Default.Edit,
                        contentDescription = "Rename voice memo",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }

                if (canDelete) IconButton(
                    onClick = onDelete,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("voice_memo_delete_${memo.id}")
                ) {
                    Icon(
                        imageVector = Icons.Default.DeleteOutline,
                        contentDescription = "Delete voice memo",
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            if (isPlaying || playbackFraction > 0f) {
                LinearProgressIndicator(
                    progress = { playbackFraction },
                    modifier = Modifier.fillMaxWidth()
                )
            }

            if (memo.isTranscribed) {
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = memo.transcript,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (memo.addedToScope) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.CheckCircle,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.tertiary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = "Added to Scope Notes",
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = MaterialTheme.colorScheme.tertiary
                                    )
                                }
                            } else {
                                TextButton(
                                    onClick = onAddToScope,
                                    modifier = Modifier.testTag("voice_memo_push_scope_${memo.id}")
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.NoteAdd,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(4.dp))
                                    Text(stringResource(R.string.voice_memos_add_to_scope))
                                }
                            }

                            TextButton(
                                onClick = onTranscribe,
                                enabled = !anyTranscriptionRunning && !isRecording
                            ) {
                                Text("Re-transcribe")
                            }
                        }
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (isOnline) "Saved audio • Ready to transcribe" else "Saved offline • Transcribe when online",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    FilledTonalButton(
                        onClick = onTranscribe,
                        enabled = !anyTranscriptionRunning && !isRecording,
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("voice_memo_transcribe_${memo.id}")
                    ) {
                        if (isTranscribing) {
                            CircularProgressIndicator(
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("Transcribing…")
                        } else {
                            Icon(
                                imageVector = Icons.Default.AutoAwesome,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.voice_memos_transcribe))
                        }
                    }
                }
            }
        }
    }
}
