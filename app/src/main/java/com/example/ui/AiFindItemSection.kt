package com.example.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.AiItemLookupResult
import com.example.data.PriceBookItemEntity
import com.example.domain.EstimateCalculator
import com.example.domain.ItemList
import com.example.domain.LowesFirstLookup
import com.example.domain.RetailStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * "AI Find" mode of the Add Item sheet. The user types what they need, the AI checks
 * Lowe's first (then other stores only if Lowe's doesn't carry it), and the user reviews
 * the name, price and quantity before adding it to the quote. With one item to a line, the
 * whole list is looked up together.
 */
@Composable
fun AiFindItemSection(
    initialQuery: String,
    onFind: suspend (query: String, onProgress: (String) -> Unit) -> AiItemLookupResult,
    onAdd: (result: AiItemLookupResult, qty: Double, laborHours: Double, alsoSaveToPriceBook: Boolean) -> Unit,
    /** Looks up a list together and opens it for review. Null leaves this to one item at a time. */
    onFindList: (suspend (entries: List<ItemList.Entry>, onProgress: (String) -> Unit) -> Unit)? = null,
    priceBook: List<PriceBookItemEntity> = emptyList()
) {
    val scope = rememberCoroutineScope()
    val uriHandler = LocalUriHandler.current

    var query by remember { mutableStateOf(initialQuery) }
    var searchJob by remember { mutableStateOf<Job?>(null) }
    var statusText by remember { mutableStateOf("") }
    var errorText by remember { mutableStateOf("") }
    var result by remember { mutableStateOf<AiItemLookupResult?>(null) }

    // Editable fields once a result comes back.
    var nameText by remember { mutableStateOf("") }
    var costText by remember { mutableStateOf("") }
    var unitText by remember { mutableStateOf("each") }
    var qtyText by remember { mutableStateOf("1") }
    var laborPerUnitText by remember { mutableStateOf("") }
    var saveToBook by remember { mutableStateOf(false) }

    val isSearching = searchJob?.isActive == true
    val list = remember(query) { if (onFindList == null) emptyList() else ItemList.parse(query) }
    val isList = list.size > 1
    val tooMany = list.size > ItemList.MAX_ITEMS
    val inBook = remember(list, priceBook) {
        if (isList) list.count { ItemList.inBook(it, priceBook, System.currentTimeMillis()) != null } else 0
    }

    fun startSearch() {
        val clean = LowesFirstLookup.cleanQuery(query)
        if (clean.isBlank() || isSearching || tooMany) return
        errorText = ""
        result = null
        statusText = "Checking Lowe's…"
        searchJob = scope.launch {
            try {
                if (isList && onFindList != null) {
                    onFindList(list) { msg -> statusText = msg }
                    return@launch
                }
                val found = onFind(clean) { msg -> statusText = msg }
                result = found
                nameText = found.itemName
                costText = if (found.unitCost > 0.0) formatMoneyInput(found.unitCost) else ""
                unitText = found.unit.ifBlank { "each" }
                laborPerUnitText = if (found.defaultLaborHrs > 0.0) formatMoneyInput(found.defaultLaborHrs) else ""
                saveToBook = found.lowesItemNumber.isNotBlank()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                errorText = e.message ?: "Couldn't look that up. Try different words."
            } finally {
                statusText = ""
                searchJob = null
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 480.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = if (onFindList == null) {
                "Describe the item. We check Lowe's first, and only look at other stores if Lowe's doesn't carry it."
            } else {
                "Type one item, or a whole list with one item to a line. No item numbers needed. We check Lowe's first."
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            label = { Text("What do you need?") },
            placeholder = { Text(if (onFindList == null) "e.g., 1/2 in 4x8 drywall" else "20 2x4x8 studs\n6 sheets 1/2 in drywall\n1 box drywall screws") },
            singleLine = onFindList == null,
            minLines = if (onFindList == null) 1 else 3,
            maxLines = if (onFindList == null) 1 else 8,
            enabled = !isSearching,
            keyboardOptions = if (onFindList == null) KeyboardOptions(imeAction = ImeAction.Search) else KeyboardOptions.Default,
            keyboardActions = KeyboardActions(onSearch = { startSearch() }),
            trailingIcon = {
                if (query.isNotEmpty() && !isSearching) {
                    IconButton(onClick = { query = "" }) {
                        Icon(Icons.Default.Close, contentDescription = "Clear")
                    }
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .testTag("ai_find_query_input")
        )

        if (isList) {
            val toFind = list.size - inBook
            Text(
                text = when {
                    tooMany -> "That's ${list.size} items. Look up ${ItemList.MAX_ITEMS} or fewer at a time."
                    toFind == 0 -> "${list.size} items, all in your Price Book. No lookup needed."
                    inBook == 0 -> "${list.size} items, looked up together."
                    else -> "${list.size} items: $inBook from your Price Book for free, $toFind looked up together."
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (tooMany) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("ai_find_list_summary")
            )
        }

        if (isSearching) {
            OutlinedButton(
                onClick = { searchJob?.cancel() },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("ai_find_cancel_button")
            ) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
                Text(statusText.ifBlank { "Searching…" }, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.width(8.dp))
                Text("Cancel", fontWeight = FontWeight.Bold)
            }
        } else {
            Button(
                onClick = { startSearch() },
                enabled = LowesFirstLookup.cleanQuery(query).isNotBlank() && !tooMany,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("ai_find_search_button")
            ) {
                Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (isList) "Price all ${list.size} items" else if (result == null) "Find at Lowe's" else "Search again", fontWeight = FontWeight.Bold)
            }
        }

        if (errorText.isNotBlank()) {
            Surface(
                color = MaterialTheme.colorScheme.errorContainer,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = errorText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }

        result?.let { found ->
            val isLowes = found.store == RetailStore.LOWES
            Surface(
                color = if (isLowes) {
                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f)
                } else {
                    MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.6f)
                },
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("ai_find_store_badge")
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = when {
                                isLowes && found.lowesItemNumber.isNotBlank() -> "Found at Lowe's • Item #${found.lowesItemNumber}"
                                isLowes -> "Found at Lowe's"
                                else -> "Not at Lowe's • Priced from ${found.store.label}"
                            },
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (isLowes) CopyItemNumber(found.lowesItemNumber)
                    }
                    if (found.standardSpec.isNotBlank()) {
                        Text(
                            text = found.standardSpec,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = "AI price — check it before sending the quote.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            OutlinedTextField(
                value = nameText,
                onValueChange = { nameText = it },
                label = { Text("Item Name") },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("ai_find_name_input")
            )

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = costText,
                    onValueChange = { costText = it },
                    label = { Text("Price ($)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("ai_find_cost_input")
                )
                OutlinedTextField(
                    value = unitText,
                    onValueChange = { unitText = it },
                    label = { Text("Per") },
                    singleLine = true,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("ai_find_unit_input")
                )
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = qtyText,
                    onValueChange = { qtyText = it },
                    label = { Text("Quantity") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("ai_find_qty_input")
                )
                OutlinedTextField(
                    value = laborPerUnitText,
                    onValueChange = { laborPerUnitText = it },
                    label = { Text("Labor hrs each") },
                    placeholder = { Text("0.0") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("ai_find_labor_input")
                )
            }

            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { saveToBook = !saveToBook }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.estimate_add_custom_save_to_pb),
                            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
                        )
                        Text(
                            text = if (found.lowesItemNumber.isNotBlank()) {
                                "Saved under Lowe's #${found.lowesItemNumber} so price refresh can update it"
                            } else {
                                "Saves this item and price for future quotes"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Switch(
                        checked = saveToBook,
                        onCheckedChange = { saveToBook = it },
                        modifier = Modifier.testTag("ai_find_save_pricebook_switch")
                    )
                }
            }

            val links = buildList {
                if (found.productUrl.isNotBlank()) add("Product page (${found.store.label})" to found.productUrl)
                found.sources.take(3).forEach { add(it.title to it.uri) }
                if (!isLowes) add("Search Lowe's yourself" to LowesFirstLookup.lowesSearchUrl(query))
            }.distinctBy { it.second }
            links.forEach { (title, uri) ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { runCatching { uriHandler.openUri(uri) } }
                        .padding(vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = title,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            val qty = qtyText.toDoubleOrNull()?.takeIf { it > 0.0 } ?: 0.0
            val unitCost = costText.toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0
            val laborEach = laborPerUnitText.toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0
            val canAdd = nameText.isNotBlank() && qty > 0.0

            Button(
                onClick = {
                    if (!canAdd) return@Button
                    onAdd(
                        found.copy(
                            itemName = nameText.trim(),
                            unit = unitText.trim().ifBlank { "each" },
                            unitCost = unitCost,
                            defaultLaborHrs = laborEach
                        ),
                        qty,
                        laborEach * qty,
                        saveToBook
                    )
                },
                enabled = canAdd,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary
                ),
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("ai_find_add_button")
            ) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "${stringResource(R.string.estimate_add_to_quote_cta)} • ${EstimateCalculator.formatCurrency(qty * unitCost)}",
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

private fun formatMoneyInput(value: Double): String =
    String.format(Locale.US, "%.2f", value).trimEnd('0').trimEnd('.')
