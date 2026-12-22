package com.example.ui

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.example.data.PriceBookItemEntity

/** Asked before a draft is marked sent, printed or shared with prices that need a fresh look. */
@Composable
fun OldPriceWarningDialog(
    itemNames: List<String>,
    onRefresh: () -> Unit,
    onSendAnyway: () -> Unit,
    onDismiss: () -> Unit
) {
    val shown = itemNames.take(5).joinToString("\n") { "• $it" }
    val more = if (itemNames.size > 5) "\n…and ${itemNames.size - 5} more" else ""
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (itemNames.size == 1) "1 price needs a look" else "${itemNames.size} prices need a look") },
        text = {
            Text(
                "These are over ${PriceBookItemEntity.PRICE_FRESH_DAYS} days old or have no price:\n\n$shown$more\n\n" +
                    "Refresh them, check the total, then send."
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
