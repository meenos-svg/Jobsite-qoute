package com.example.domain

import android.content.Context
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
import android.util.Log
import java.io.File
import kotlin.math.min

private const val TAG = "VoiceMemoAudio"

data class RecordedAudioResult(
    val file: File,
    val durationMs: Long
)

/**
 * Lightweight, lifecycle-safe wrapper over Android's MediaRecorder (MPEG-4/AAC mono)
 * and MediaPlayer for short onsite contractor voice memos.
 */
class VoiceMemoAudioController(private val appContext: Context) {

    companion object {
        /** Max short voice memo length: 3 minutes (keeps files compact ~1.4MB and fast to transcribe). */
        const val MAX_MEMO_DURATION_MS = 180_000L

        fun formatDuration(durationMs: Long): String {
            val totalSeconds = (durationMs.coerceAtLeast(0L) / 1000L)
            val minutes = totalSeconds / 60L
            val seconds = totalSeconds % 60L
            return String.format("%02d:%02d", minutes, seconds)
        }
    }

    private var recorder: MediaRecorder? = null
    private var activeRecordingFile: File? = null
    private var recordingStartMs: Long = 0L

    private var player: MediaPlayer? = null
    private var playingMemoId: Long? = null

    val isRecording: Boolean
        get() = recorder != null

    val currentPlayingMemoId: Long?
        get() = playingMemoId

    fun startRecording(outputFile: File): Result<Unit> {
        stopPlayback()
        if (recorder != null) {
            cancelRecording()
        }
        return runCatching {
            outputFile.parentFile?.mkdirs()
            val mr = createMediaRecorder()
            mr.setAudioSource(MediaRecorder.AudioSource.MIC)
            mr.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            mr.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            mr.setAudioEncodingBitRate(64_000)
            mr.setAudioSamplingRate(44_100)
            mr.setAudioChannels(1)
            mr.setMaxDuration(MAX_MEMO_DURATION_MS.toInt())
            mr.setOutputFile(outputFile.absolutePath)
            mr.prepare()
            mr.start()

            recorder = mr
            activeRecordingFile = outputFile
            recordingStartMs = System.currentTimeMillis()
        }.onFailure { err ->
            Log.e(TAG, "Failed to start audio recording", err)
            runCatching { recorder?.release() }
            recorder = null
            runCatching { outputFile.delete() }
            activeRecordingFile = null
            recordingStartMs = 0L
        }
    }

    fun currentRecordingElapsedMs(): Long {
        if (recorder == null || recordingStartMs <= 0L) return 0L
        return (System.currentTimeMillis() - recordingStartMs).coerceAtLeast(0L)
    }

    /** Normalized live microphone amplitude in 0f..1f for level meter visualization. */
    fun pollNormalizedAmplitude(): Float {
        val mr = recorder ?: return 0f
        return runCatching {
            val raw = mr.maxAmplitude.coerceAtLeast(0)
            min(1f, raw / 18_000f)
        }.getOrDefault(0f)
    }

    fun stopAndSaveRecording(): Result<RecordedAudioResult> {
        val mr = recorder ?: return Result.failure(IllegalStateException("Not currently recording."))
        val file = activeRecordingFile ?: return Result.failure(IllegalStateException("Missing recording output file."))
        val elapsedMs = (System.currentTimeMillis() - recordingStartMs).coerceAtLeast(500L)

        recorder = null
        activeRecordingFile = null
        recordingStartMs = 0L

        return runCatching {
            mr.stop()
            mr.release()
            if (!file.exists() || file.length() <= 0L) {
                runCatching { file.delete() }
                throw IllegalStateException("Recorded audio was too short or empty.")
            }
            RecordedAudioResult(file = file, durationMs = elapsedMs)
        }.onFailure { err ->
            Log.e(TAG, "Error stopping audio recorder", err)
            runCatching { mr.release() }
            runCatching { file.delete() }
        }
    }

    fun cancelRecording() {
        val mr = recorder
        val file = activeRecordingFile
        recorder = null
        activeRecordingFile = null
        recordingStartMs = 0L
        if (mr != null) {
            runCatching { mr.stop() }
            runCatching { mr.release() }
        }
        if (file != null) {
            runCatching { file.delete() }
        }
    }

    fun togglePlayback(
        memoId: Long,
        filePath: String,
        onCompletion: () -> Unit,
        onError: (String) -> Unit
    ): Boolean {
        if (isRecording) {
            onError("Stop recording before playing a voice memo.")
            return false
        }

        // Toggle pause/resume on the same memo
        val existing = player
        if (existing != null && playingMemoId == memoId) {
            return if (existing.isPlaying) {
                runCatching { existing.pause() }
                false
            } else {
                runCatching { existing.start() }
                true
            }
        }

        stopPlayback()
        val audioFile = File(filePath)
        if (!audioFile.exists() || !audioFile.isFile) {
            onError("Audio file not found on device.")
            return false
        }

        return runCatching {
            val mp = MediaPlayer().apply {
                setDataSource(audioFile.absolutePath)
                setOnCompletionListener {
                    playingMemoId = null
                    runCatching { release() }
                    player = null
                    onCompletion()
                }
                setOnErrorListener { _, _, _ ->
                    stopPlayback()
                    onError("Unable to play this voice memo.")
                    true
                }
                prepare()
                start()
            }
            player = mp
            playingMemoId = memoId
            true
        }.getOrElse { err ->
            Log.e(TAG, "Playback error", err)
            stopPlayback()
            onError(err.localizedMessage ?: "Failed to play audio file.")
            false
        }
    }

    fun isActivelyPlaying(memoId: Long): Boolean {
        val mp = player ?: return false
        return playingMemoId == memoId && runCatching { mp.isPlaying }.getOrDefault(false)
    }

    fun playbackProgressFraction(memoId: Long): Float {
        val mp = player ?: return 0f
        if (playingMemoId != memoId) return 0f
        return runCatching {
            val dur = mp.duration.coerceAtLeast(1)
            (mp.currentPosition.toFloat() / dur.toFloat()).coerceIn(0f, 1f)
        }.getOrDefault(0f)
    }

    fun playbackPositionMs(memoId: Long): Long {
        val mp = player ?: return 0L
        if (playingMemoId != memoId) return 0L
        return runCatching { mp.currentPosition.toLong().coerceAtLeast(0L) }.getOrDefault(0L)
    }

    fun stopPlayback() {
        val mp = player
        player = null
        playingMemoId = null
        if (mp != null) {
            runCatching {
                if (mp.isPlaying) mp.stop()
            }
            runCatching { mp.release() }
        }
    }

    fun release() {
        cancelRecording()
        stopPlayback()
    }

    @Suppress("DEPRECATION")
    private fun createMediaRecorder(): MediaRecorder {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(appContext)
        } else {
            MediaRecorder()
        }
    }
}
