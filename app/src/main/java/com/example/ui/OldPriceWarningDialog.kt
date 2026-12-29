package com.example.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag

/**
 * Asked before a quote is marked sent, printed or shared with [missing] prices or [old] ones that need a fresh look.
 * It names every missing one, since the client's copy shows section prices only and a $0 item doesn't stand out there.
 */
@Composable
fun OldPriceWarningDialog(
    quoteTitle: String,
    missing: List<String>,
    old: List<String>,
    canRefresh: Boolean,
    numbers: List<String> = emptyList(),
    onRefresh: () -> Unit,
    onSendAnyway: () -> Unit,
    onDismiss: () -> Unit
) {
    fun list(items: List<String>) = items.joinToString("\n") { "• $it" }
    val oldShown = list(old.take(5)) + if (old.size > 5) "\n…and ${old.size - 5} more" else ""
    val body = listOfNotNull(
        "On $quoteTitle:",
        list(missing).takeIf { missing.isNotEmpty() },
        (if (missing.isEmpty()) oldShown else "Also need a fresh look:\n$oldShown").takeIf { old.isNotEmpty() },
        "These items add \$0 for materials until you price them.".takeIf { missing.isNotEmpty() },
        ("Item numbers from a search that nobody has checked:\n" + list(numbers.take(5)) + (if (numbers.size > 5) "\n…and ${numbers.size - 5} more" else "") +
            "\nTap an item on the quote to say its number is right or change it.").takeIf { numbers.isNotEmpty() },
        "Refreshing only looks up these. Check the total after, then send.".takeIf { canRefresh }
    ).joinToString("\n\n")
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                when {
                    missing.size == 1 -> "1 item is missing a price"
                    missing.isNotEmpty() -> "${missing.size} items are missing a price"
                    old.isEmpty() -> if (numbers.size == 1) "1 item number to check" else "${numbers.size} item numbers to check"
                    old.size == 1 -> "1 price needs a look"
                    else -> "${old.size} prices need a look"
                }
            )
        },
        text = { Text(body, modifier = Modifier.verticalScroll(rememberScrollState())) },
        confirmButton = {
            if (canRefresh) {
                Button(onClick = onRefresh, modifier = Modifier.testTag("old_prices_refresh")) { Text("Refresh prices first") }
            } else {
                Button(onClick = onDismiss, modifier = Modifier.testTag("old_prices_go_back")) { Text("Go back and fix") }
            }
        },
        dismissButton = {
            Row {
                if (canRefresh) TextButton(onClick = onDismiss, modifier = Modifier.testTag("old_prices_go_back")) { Text("Go back") }
                TextButton(onClick = onSendAnyway, modifier = Modifier.testTag("old_prices_send_anyway")) { Text("Send anyway") }
            }
        }
    )
}
