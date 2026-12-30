package com.example.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.domain.EstimateCalculator
import com.example.domain.QuoteLookup

/** Kept apart from the quote, so typing in the list doesn't redraw the whole screen. */
@Composable
internal fun QuoteLookupHost(viewModel: JobSiteViewModel) {
    val ui = viewModel.quoteLookup.collectAsState().value ?: return
    val rows = ui.rows
    if (rows == null) {
        AlertDialog(
            // Back stops it. Tapping outside doesn't, as that would throw away searches already used
            onDismissRequest = viewModel::stopQuoteLookup,
            properties = DialogProperties(dismissOnClickOutside = false),
            title = { Text("Asking Google…") },
            text = {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(24.dp))
                    Text(if (ui.secondLook > 0) "Looking again for ${ui.secondLook} item(s) the first search missed." else if (ui.total > 0) "Finding item numbers and prices for ${ui.total} item(s). This can take a minute." else "Getting the list ready.")
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = viewModel::stopQuoteLookup) { Text("Stop") } }
        )
        return
    }
    QuoteLookupPage(rows, ui.missed, ui.searches, viewModel::changeQuoteLookupRow, viewModel::useQuoteLookup, viewModel::closeQuoteLookup, viewModel::notAtMyStore)
}

/** The whole page. Back and the X at the top both close it. */
@Composable
internal fun QuoteLookupPage(
    rows: List<QuoteLookup.Row>,
    missed: List<Pair<String, String>>,
    searches: List<String>,
    onChange: (QuoteLookup.Row) -> Unit,
    onUse: () -> Unit,
    onClose: () -> Unit,
    onNotAtStore: (String) -> Unit = {}
) {
    val uriHandler = LocalUriHandler.current
    // Without decorFitsSystemWindows = false a full-height page runs off the bottom of the phone, buttons and all
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false, decorFitsSystemWindows = false)) {
        Surface(Modifier.fillMaxSize()) {
            QuoteLookupReview(rows, missed, searches, onChange, onUse, onClose, onNotAtStore) { runCatching { uriHandler.openUri(it) } }
        }
    }
}

@Composable
internal fun QuoteLookupReview(
    rows: List<QuoteLookup.Row>,
    missed: List<Pair<String, String>>,
    searches: List<String>,
    onChange: (QuoteLookup.Row) -> Unit,
    onUse: () -> Unit,
    onClose: () -> Unit,
    onNotAtStore: (String) -> Unit = {},
    onOpen: (String) -> Unit
) {
    val ticked = rows.filter { it.use }
    Column(Modifier.fillMaxSize().systemBarsPadding().imePadding().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Check what Google found", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            IconButton(onClick = onClose, modifier = Modifier.testTag("quote_lookup_close")) { Icon(Icons.Default.Close, contentDescription = "Close") }
        }
        LazyColumn(Modifier.weight(1f).testTag("quote_lookup_list"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item(key = "how") {
                Text(
                    if (rows.isEmpty()) "Nothing was found this time." else "These numbers may be wrong. Copy each one into the Lowe's app, and tick it if it's the right item. Only ticked items go on the quote.",
                    style = MaterialTheme.typography.bodyMedium
                )
            }
            items(rows, key = { it.id }) { QuoteLookupCard(it, onChange, onNotAtStore, onOpen) }
            if (missed.isNotEmpty()) item(key = "missed") {
                Column {
                    Text("Not found (${missed.size})", style = MaterialTheme.typography.titleSmall)
                    missed.forEach { (name, why) ->
                        Text("$name: $why", style = MaterialTheme.typography.bodySmall)
                        TextButton(onClick = { onOpen(QuoteLookup.googleUrl("Lowe's $name")) }) { Text("See on Google") }
                    }
                }
            }
            if (searches.isNotEmpty()) item(key = "searches") {
                Column {
                    Text("Searches on Google", style = MaterialTheme.typography.titleSmall)
                    searches.forEach { q ->
                        TextButton(onClick = { onOpen(QuoteLookup.googleUrl(q)) }) { Text(q, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    }
                }
            }
        }
        if (rows.isNotEmpty()) Button(
            onClick = onUse,
            enabled = ticked.isNotEmpty() && ticked.none { it.badPrice },
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("quote_lookup_use")
        ) { Text("Put ${ticked.sumOf { it.lines.size }} on the quote") }
        TextButton(onClick = onClose, modifier = Modifier.fillMaxWidth()) { Text(if (rows.isEmpty()) "Close" else "Close without using these") }
    }
}

@Composable
private fun QuoteLookupCard(row: QuoteLookup.Row, onChange: (QuoteLookup.Row) -> Unit, onNotAtStore: (String) -> Unit, onOpen: (String) -> Unit) {
    var showOthers by rememberSaveable(row.id) { mutableStateOf(false) }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = row.use, onCheckedChange = { onChange(row.copy(use = it)) }, modifier = Modifier.testTag("lookup_tick_${row.id}"))
                Column(Modifier.weight(1f)) {
                    Text(row.name + if (row.lines.size > 1) " (${row.lines.size} lines)" else "", style = MaterialTheme.typography.labelLarge)
                    if (row.choice.title.isNotBlank()) Text(row.choice.title, style = MaterialTheme.typography.bodyMedium)
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Item #${row.choice.itemNumber}", style = MaterialTheme.typography.labelLarge)
                CopyItemNumber(row.choice.itemNumber)
                TextButton(onClick = { onOpen(QuoteLookup.googleUrl("Lowe's ${row.choice.itemNumber} ${row.choice.title.ifBlank { row.name }}")) }) { Text("See on Google") }
            }
            if (row.byFoot && row.priceText.isBlank()) Text(
                "Priced by the ${row.unit}, so only the item number goes on. The price stays at ${EstimateCalculator.formatCurrency(row.before)}.",
                style = MaterialTheme.typography.bodySmall
            ) else OutlinedTextField(
                value = row.priceText,
                onValueChange = { onChange(row.type(it)) },
                label = { Text("Price for one (${row.unit})") },
                prefix = { Text("$") },
                singleLine = true,
                isError = row.badPrice,
                supportingText = { Text(priceWords(row)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.fillMaxWidth().testTag("lookup_price_${row.id}")
            )
            if (row.otherSize) Text("The size doesn't match the item on your quote.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            if (row.farOff) Text(
                "Far from the ${EstimateCalculator.formatCurrency(row.before)} on the quote. It may be a pack price or another size.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error
            )
            if (row.choice.title.isNotBlank()) TextButton(onClick = { onNotAtStore(row.choice.itemNumber) }, modifier = Modifier.testTag("lookup_not_sold_${row.choice.itemNumber}")) { Text("Not at my store") }
            if (row.choices.size > 1) {
                TextButton(onClick = { showOthers = !showOthers }, modifier = Modifier.testTag("lookup_others_${row.id}")) {
                    Text(if (showOthers) "Hide the others" else "Not it? See ${row.choices.size - 1} more")
                }
                if (showOthers) row.choices.forEachIndexed { i, c ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = i == row.picked, onClick = { onChange(row.pick(i)) }, modifier = Modifier.testTag("lookup_pick_${c.itemNumber}"))
                        Text("${c.title} • #${c.itemNumber}" + if (c.price > 0.0) " • ${EstimateCalculator.formatCurrency(c.price)}" else "", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

private fun priceWords(row: QuoteLookup.Row): String = when {
    row.badPrice -> "That isn't a price."
    row.priceFrom == QuoteLookup.PriceFrom.GOOGLE -> "From Google" + if (row.before > 0.0) ". The quote has ${EstimateCalculator.formatCurrency(row.before)}." else ""
    row.priceFrom == QuoteLookup.PriceFrom.PRICE_BOOK -> "From your Price Book"
    row.priceFrom == QuoteLookup.PriceFrom.TYPED -> "Your price"
    row.before > 0.0 -> "No price found. Left blank, it stays at ${EstimateCalculator.formatCurrency(row.before)}."
    else -> "No price found. Type your store's price."
}
