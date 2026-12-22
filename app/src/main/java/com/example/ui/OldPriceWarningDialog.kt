package com.example.ui

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag

/** Asked before a draft is marked sent, printed or shared with prices that need a fresh look. */
@Composable
fun OldPriceWarningDialog(
    quoteTitle: String,
    items: List<String>,
    onRefresh: () -> Unit,
    onSendAnyway: () -> Unit,
    onDismiss: () -> Unit
) {
    val shown = items.take(5).joinToString("\n") { "• $it" }
    val more = if (items.size > 5) "\n…and ${items.size - 5} more" else ""
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (items.size == 1) "1 price needs a look" else "${items.size} prices need a look") },
        text = {
            Text(
                "On $quoteTitle:\n\n$shown$more\n\nRefreshing only looks up these. Check the total after, then send."
            )
        },
        confirmButton = {
            Button(onClick = onRefresh, modifier = Modifier.testTag("old_prices_refresh")) { Text("Refresh prices first") }
        },
        dismissButton = {
            TextButton(onClick = onSendAnyway, modifier = Modifier.testTag("old_prices_send_anyway")) { Text("Send anyway") }
        }
    )
}
