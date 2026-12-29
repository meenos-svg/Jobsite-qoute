package com.example.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.PriceBookItemEntity
import com.example.domain.DoorHand
import com.example.domain.EstimateCalculator
import com.example.domain.LowesCandidate
import com.example.domain.LowesFind
import com.example.domain.LowesFirstLookup
import com.example.domain.StagedScopeReviewItem
import com.example.domain.UnitPrice
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

internal fun shortDate(ms: Long): String = SimpleDateFormat("MMM d, yyyy", Locale.US).format(Date(ms))

/** Shows a "Find at Lowe's" search while it runs, and if it didn't settle on a number, why not and what to do next. */
@Composable
internal fun LowesFindDialog(
    itemName: String,
    unit: String,
    result: LowesFind?,
    bookRows: Map<String, PriceBookItemEntity>,
    onUse: (LowesCandidate, typedPrice: Double?) -> Unit,
    onRetry: () -> Unit,
    onClose: () -> Unit
) {
    val uriHandler = LocalUriHandler.current
    AlertDialog(
        // Back always closes it. Tapping outside a running search doesn't, as that would throw away a paid lookup
        onDismissRequest = onClose,
        properties = androidx.compose.ui.window.DialogProperties(dismissOnClickOutside = result != null),
        title = { Text(if (result == null) "Looking at Lowe's…" else itemName) },
        text = {
            if (result == null) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(24.dp))
                    Text(itemName)
                }
            } else {
                LowesFindResult(result, unit, bookRows, onUse) { runCatching { uriHandler.openUri(it) } }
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
internal fun LowesFindResult(
    result: LowesFind,
    unit: String,
    bookRows: Map<String, PriceBookItemEntity>,
    onUse: (LowesCandidate, typedPrice: Double?) -> Unit,
    onOpen: (String) -> Unit
) {
    Column(
        verticalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.verticalScroll(rememberScrollState()).testTag("lowes_find_result")
    ) {
        Text(result.why())
        val shown = result.candidates.take(4)
        val byFoot = UnitPrice.measured(unit)
        if (byFoot) Text("This line is priced by the $unit, so only the item number goes on. A whole can, sheet or box price would be charged for every $unit.")
        else if (shown.isNotEmpty() && shown.all { it.price <= 0.0 }) Text("Lowe's hides its price until you pick a store, so the search can't see it. Tap See it, then type your store's price here.")
        shown.forEach { item ->
            LowesFindCard(item, unit, bookRows[item.itemNumber], onUse, onOpen)
        }
        HorizontalDivider()
        Text("What the search did", style = MaterialTheme.typography.labelMedium)
        result.details().forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}

/** A product with no price from the search: shows what the Price Book last had, and takes the price seen at the store. */
@Composable
private fun LowesFindCard(item: LowesCandidate, unit: String, book: PriceBookItemEntity?, onUse: (LowesCandidate, Double?) -> Unit, onOpen: (String) -> Unit) {
    if (item.price > 0.0 || UnitPrice.measured(unit)) return LowesProductCard(item, { onUse(it, null) }, onOpen)
    var typed by rememberSaveable(item.itemNumber) { mutableStateOf("") }
    val price = typed.trim().removePrefix("$").replace(",", "").toDoubleOrNull()?.takeIf { it > 0.0 && it <= 100_000.0 }
    LowesProductCard(item, { onUse(it, price) }, onOpen, canUse = typed.isBlank() || price != null) {
        if (book != null && book.unitCost > 0.0) {
            val day = if (book.lastUpdated > 0L) shortDate(book.lastUpdated) else "no date"
            Text(
                "Your Price Book: ${EstimateCalculator.formatCurrency(book.unitCost)} per ${book.unit} ($day)" + if (book.isStale()) ". May be old." else "",
                style = MaterialTheme.typography.bodySmall
            )
        }
        OutlinedTextField(
            value = typed,
            onValueChange = { typed = it },
            label = { Text("Price for one ($unit)") },
            prefix = { Text("$") },
            singleLine = true,
            isError = typed.isNotBlank() && price == null,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            modifier = Modifier.fillMaxWidth().testTag("lowes_price_${item.itemNumber}")
        )
    }
}

/** One Lowe's product to pick. */
@Composable
private fun LowesProductCard(
    item: LowesCandidate,
    onUse: (LowesCandidate) -> Unit,
    onOpen: (String) -> Unit,
    canUse: Boolean = true,
    extra: @Composable () -> Unit = {}
) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(item.title, style = MaterialTheme.typography.bodyMedium)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Item #${item.itemNumber}", style = MaterialTheme.typography.labelLarge)
                CopyItemNumber(item.itemNumber)
                Text("• " + if (item.price > 0.0) EstimateCalculator.formatCurrency(item.price) else "no price shown", style = MaterialTheme.typography.labelLarge)
            }
            extra()
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { onUse(item) }, enabled = canUse, modifier = Modifier.testTag("use_lowes_${item.itemNumber}")) { Text("Use this") }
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
