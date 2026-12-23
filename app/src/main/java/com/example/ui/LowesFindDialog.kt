package com.example.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.domain.DoorHand
import com.example.domain.EstimateCalculator
import com.example.domain.LowesCandidate
import com.example.domain.LowesFind
import com.example.domain.LowesFirstLookup
import com.example.domain.StagedScopeReviewItem

/** Shows a "Find at Lowe's" search while it runs, and if it didn't settle on a number, why not and what to do next. */
@Composable
internal fun LowesFindDialog(itemName: String, result: LowesFind?, onUse: (LowesCandidate) -> Unit, onRetry: () -> Unit, onClose: () -> Unit) {
    val uriHandler = LocalUriHandler.current
    AlertDialog(
        // Tapping outside a running search would throw away a paid lookup
        onDismissRequest = { if (result != null) onClose() },
        title = { Text(if (result == null) "Looking at Lowe's…" else itemName) },
        text = {
            if (result == null) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(24.dp))
                    Text(itemName)
                }
            } else {
                LowesFindResult(result, onUse) { runCatching { uriHandler.openUri(it) } }
            }
        },
        confirmButton = {
            if (result != null) {
                TextButton(onClick = { runCatching { uriHandler.openUri(LowesFirstLookup.lowesSearchUrl(itemName)) } }) { Text("Open Lowe's") }
            }
        },
        dismissButton = {
            Row {
                if (result?.error != null) TextButton(onClick = onRetry) { Text("Try again") }
                TextButton(onClick = onClose) { Text(if (result == null) "Stop" else "Close") }
            }
        }
    )
}

@Composable
internal fun LowesFindResult(result: LowesFind, onUse: (LowesCandidate) -> Unit, onOpen: (String) -> Unit) {
    Column(
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.verticalScroll(rememberScrollState()).testTag("lowes_find_result")
    ) {
        Text(result.why())
        result.candidates.take(4).forEach { item ->
            LowesProductCard(item, onUse, onOpen)
        }
        HorizontalDivider()
        Text("What the search did", style = MaterialTheme.typography.labelMedium)
        result.details().forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

/** One Lowe's product to pick. */
@Composable
private fun LowesProductCard(item: LowesCandidate, onUse: (LowesCandidate) -> Unit, onOpen: (String) -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(item.title, style = MaterialTheme.typography.bodyMedium)
            Text(
                "Item #${item.itemNumber} • " + if (item.price > 0.0) EstimateCalculator.formatCurrency(item.price) else "no price shown",
                style = MaterialTheme.typography.labelLarge
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { onUse(item) }, modifier = Modifier.testTag("use_lowes_${item.itemNumber}")) { Text("Use this") }
                if (item.url.isNotBlank()) TextButton(onClick = { onOpen(item.url) }) { Text("See it") }
            }
        }
    }
}

/** The Lowe's items the AI Estimate found for one material, to pick from. No new search is made. */
@Composable
internal fun LowesChoicesDialog(item: StagedScopeReviewItem, onUse: (LowesCandidate) -> Unit, onClose: () -> Unit) {
    val uriHandler = LocalUriHandler.current
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(item.itemName) },
        text = { LowesChoices(item, onUse) { runCatching { uriHandler.openUri(it) } } },
        confirmButton = {
            TextButton(onClick = { runCatching { uriHandler.openUri(LowesFirstLookup.lowesSearchUrl(item.itemName)) } }) { Text("Open Lowe's") }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("None of these") } }
    )
}

@Composable
internal fun LowesChoices(item: StagedScopeReviewItem, onUse: (LowesCandidate) -> Unit, onOpen: (String) -> Unit) {
    val choices = item.otherLowesChoices
    Column(
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.verticalScroll(rememberScrollState()).testTag("lowes_choices")
    ) {
        if (choices.any { DoorHand.of(it.title) != null }) Text("Left and right hand are different items. Pick the one that matches the swing.")
        if (choices.any { !it.confirmed }) Text("Nothing shows these numbers came from Lowe's. Check before you use one.")
        choices.forEach { LowesProductCard(it, onUse, onOpen) }
    }
}
