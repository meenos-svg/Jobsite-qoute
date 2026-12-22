package com.example.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.EstimateEntity

/** Stays at the top of every tab until somebody closes it or restores the quote. */
@Composable
fun StaleQuoteBanner(title: String, moreCount: Int, onRestore: () -> Unit, onClose: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
        modifier = Modifier.fillMaxWidth().testTag("stale_quote_banner")
    ) {
        Row(modifier = Modifier.padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f).padding(vertical = 8.dp)) {
                Text(
                    "Quote went stale: $title",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    "${EstimateEntity.PENDING_EXPIRY_DAYS} days are up. It needs today's prices and has to be sent again." +
                        if (moreCount > 0) " $moreCount more after this one." else "",
                    style = MaterialTheme.typography.bodySmall
                )
            }
            TextButton(onClick = onRestore, modifier = Modifier.testTag("stale_quote_restore")) { Text("Requote") }
            IconButton(onClick = onClose, modifier = Modifier.testTag("stale_quote_close")) {
                Icon(Icons.Default.Close, contentDescription = "Close")
            }
        }
    }
}
