package com.example.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.AiProgress
import kotlinx.coroutines.delay

/**
 * Shows what an AI task is doing while it runs: a bar that fills toward the usual finish time,
 * the current step, and seconds elapsed. The AI doesn't report a real percentage, so the bar is
 * time-based and stops short of full until the answer arrives.
 *
 * The clock starts when this panel first appears and resets when it leaves the screen, so callers
 * show it only while their task is [AiTaskState.Loading].
 */
@Composable
fun AiProgressPanel(
    label: String,
    state: AiTaskState.Loading,
    expectedSeconds: Int,
    modifier: Modifier = Modifier
) {
    val startedAt = remember { System.currentTimeMillis() }
    var now by remember { mutableLongStateOf(startedAt) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(250L)
            now = System.currentTimeMillis()
        }
    }
    val elapsedMs = now - startedAt
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.labelLarge)
            Text(
                AiProgress.elapsedLabel(elapsedMs),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        LinearProgressIndicator(
            progress = { AiProgress.fraction(elapsedMs, expectedSeconds) },
            modifier = Modifier.fillMaxWidth()
        )
        Text(
            state.statusMessage,
            style = MaterialTheme.typography.bodySmall,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        if (AiProgress.isSlow(elapsedMs, expectedSeconds)) {
            Text(
                "Taking longer than usual — weak signal or a big job.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
