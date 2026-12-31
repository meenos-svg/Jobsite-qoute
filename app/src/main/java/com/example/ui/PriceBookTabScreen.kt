package com.example.ui

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.TableView
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.BarcodeScanDestination
import com.example.data.BatchRefreshOutcome
import com.example.data.CloudSyncUiState
import com.example.data.ConstructionCategories
import com.example.data.PriceBookIdNormalizer
import com.example.data.PriceBookItemEntity
import com.example.data.ReceiptScanOutcome
import com.example.data.StarterPriceBook
import com.example.domain.EstimateCalculator
import com.example.domain.LaborDefaults
import com.example.domain.NumberCheck
import com.example.domain.OldPrices
import com.example.ui.theme.MonoNumberMedium
import com.example.ui.theme.MonoNumberSmall
import com.example.ui.theme.ProfitGreen
import com.example.ui.theme.ProfitGreenBright
import com.example.ui.theme.ProfitGreenContainer
import com.example.ui.theme.ProfitGreenDarkContainer
import com.example.ui.theme.ProfitGreenOnContainer
import com.example.ui.theme.ProfitGreenOnDarkContainer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun PriceBookTabScreen(
    state: JobSiteUiState,
    viewModel: JobSiteViewModel,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val isAdmin = state.cloudSyncState.isAdmin
    var searchQuery by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf("All") }
    var editingItem by remember { mutableStateOf<PriceBookItemEntity?>(null) }
    var pendingDeleteItem by remember { mutableStateOf<PriceBookItemEntity?>(null) }
    var showMenu by remember { mutableStateOf(false) }
    var showAddDialog by remember { mutableStateOf(false) }
    var showPriceBookInfoSheet by remember { mutableStateOf(false) }

    val receiptPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        uri?.let { viewModel.scanReceiptImage(it) }
    }

    val exportJsonLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                runCatching {
                    val json = viewModel.generatePriceBookJson()
                    withContext(Dispatchers.IO) {
                        context.contentResolver.openOutputStream(uri)?.use { out ->
                            out.write(json.toByteArray(Charsets.UTF_8))
                        }
                    }
                    viewModel.notifyMessage("Exported Price Book JSON successfully.")
                }.onFailure {
                    viewModel.notifyMessage("Export failed: ${it.localizedMessage}")
                }
            }
        }
    }

    val importJsonLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                runCatching {
                    val raw = withContext(Dispatchers.IO) {
                        context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                    }
                    if (!raw.isNullOrBlank()) {
                        viewModel.importPriceBookJson(raw)
                    } else {
                        viewModel.notifyMessage("Selected JSON file was empty.")
                    }
                }.onFailure {
                    viewModel.notifyMessage("Could not read file: ${it.localizedMessage}")
                }
            }
        }
    }

    val importCsvLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                runCatching {
                    val displayName = withContext(Dispatchers.IO) {
                        resolveDocumentDisplayName(context, uri) ?: "materials.csv"
                    }
                    val raw = withContext(Dispatchers.IO) {
                        context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                    }
                    if (!raw.isNullOrBlank()) {
                        viewModel.preparePriceBookCsvImport(raw, displayName)
                    } else {
                        viewModel.notifyMessage("Selected CSV spreadsheet was empty.")
                    }
                }.onFailure {
                    viewModel.notifyMessage("Could not read CSV file: ${it.localizedMessage}")
                }
            }
        }
    }

    val exportCsvTemplateLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                runCatching {
                    val csv = viewModel.generatePriceBookCsvTemplate()
                    withContext(Dispatchers.IO) {
                        context.contentResolver.openOutputStream(uri)?.use { out ->
                            out.write(csv.toByteArray(Charsets.UTF_8))
                        }
                    }
                    viewModel.notifyMessage("Saved sample Price Book CSV template.")
                }.onFailure {
                    viewModel.notifyMessage("Template save failed: ${it.localizedMessage}")
                }
            }
        }
    }

    val pricePdfLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) viewModel.importPriceBookPdf(uri)
    }

    val exportCsvLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/csv")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                runCatching {
                    val csv = viewModel.generatePriceBookCsvExport()
                    withContext(Dispatchers.IO) {
                        context.contentResolver.openOutputStream(uri)?.use { out ->
                            out.write(csv.toByteArray(Charsets.UTF_8))
                        }
                    }
                    viewModel.notifyMessage("Exported Company Price Book CSV successfully.")
                }.onFailure {
                    viewModel.notifyMessage("CSV export failed: ${it.localizedMessage}")
                }
            }
        }
    }

    val now = remember(state.priceBook) { System.currentTimeMillis() }
    val oldOnQuote = state.priceBookSync.oldOnQuote
    val isOnline = state.priceBookSync.isOnline
    val numberMarks by viewModel.numberMarks.collectAsState()
    val lookingUp = state.priceLookupAiState as? AiTaskState.Loading
    val scanning = state.receiptScanAiState as? AiTaskState.Loading

    val categories = remember(state.priceBook) {
        listOf("All") + state.priceBook.map { it.category }.distinct().sorted()
    }
    val filteredItems = remember(state.priceBook, searchQuery, selectedCategory) {
        state.priceBook.filter {
            (selectedCategory == "All" || it.category.equals(selectedCategory, ignoreCase = true)) && priceBookMatches(it, searchQuery)
        }
    }
    // Items that take time to install but have no labor yet would quote at $0 labor
    val missingLaborCount = remember(state.priceBook) {
        state.priceBook.count { it.defaultLaborHrs <= 0.0 && !LaborDefaults.needsNoLabor(it.category, it.unit, it.itemName) }
    }
    val menu = listOfNotNull(
        QuoteMenuItem("Scan a barcode", Icons.Default.QrCodeScanner, "pricebook_scan_barcode_button") {
            viewModel.openBarcodeScanner(BarcodeScanDestination.PRICE_BOOK_PREFERRED)
        },
        QuoteMenuItem("Scan a receipt", Icons.AutoMirrored.Filled.ReceiptLong, "scan_receipt_button", enabled = scanning == null && lookingUp == null) {
            receiptPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        },
        QuoteMenuItem("Bring in a price list (PDF)", Icons.Default.PictureAsPdf, "import_pricebook_pdf_button", enabled = scanning == null) {
            pricePdfLauncher.launch(arrayOf("application/pdf"))
        },
        QuoteMenuItem("Bring in a spreadsheet (CSV)", Icons.Default.UploadFile, "import_pricebook_csv_button") { viewModel.openPriceBookCsvImportModal() },
        if (isAdmin && missingLaborCount > 0) {
            QuoteMenuItem("Fill in missing labor ($missingLaborCount)", Icons.Default.Schedule, "pricebook_fill_missing_labor_button") { viewModel.fillMissingPriceBookLabor() }
        } else null,
        QuoteMenuItem("Save as a spreadsheet (CSV)", Icons.Default.TableView, "export_pricebook_csv_button") { exportCsvLauncher.launch("jobsite_price_book.csv") },
        QuoteMenuItem("Back up the Price Book", Icons.Default.Download, "export_pricebook_json_button") { exportJsonLauncher.launch("jobsite_price_book.json") },
        QuoteMenuItem("Restore a backup", Icons.Default.Upload, "import_pricebook_json_button") { importJsonLauncher.launch(arrayOf("application/json", "text/plain")) },
        QuoteMenuItem("How the Price Book works", Icons.Outlined.Info, "pricebook_info_button") { showPriceBookInfoSheet = true }
    )

    LazyColumn(
        modifier = modifier.fillMaxSize().testTag("pricebook_list"),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "search") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                        trailingIcon = if (searchQuery.isEmpty()) null else {
                            { IconButton(onClick = { searchQuery = "" }, modifier = Modifier.testTag("pricebook_search_clear")) { Icon(Icons.Default.Close, contentDescription = "Clear the search") } }
                        },
                        placeholder = { Text(stringResource(R.string.pricebook_search_hint), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        singleLine = true,
                        modifier = Modifier.weight(1f).testTag("pricebook_search_input")
                    )
                    Box {
                        IconButton(onClick = { showMenu = true }, modifier = Modifier.size(48.dp).testTag("pricebook_more_button")) {
                            Icon(Icons.Default.MoreVert, contentDescription = "More for the Price Book")
                        }
                        QuoteMenu(showMenu, menu) { showMenu = false }
                    }
                }
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(categories) { cat ->
                        FilterChip(selected = selectedCategory == cat, onClick = { selectedCategory = cat }, label = { Text(cat) })
                    }
                }
            }
        }

        // Only here while something is running, went wrong or needs him
        if (lookingUp != null || scanning != null) item(key = "working") {
            Column(Modifier.fillMaxWidth().testTag("pricebook_working"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text((lookingUp ?: scanning)?.statusMessage.orEmpty(), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                    if (lookingUp != null) TextButton(
                        onClick = { viewModel.cancelBatchRefreshPrices() },
                        modifier = Modifier.heightIn(min = 48.dp).testTag("batch_refresh_stop_button")
                    ) { Text(stringResource(R.string.pricebook_batch_stop), color = MaterialTheme.colorScheme.error) }
                }
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
        }
        (state.priceLookupAiState as? AiTaskState.Error)?.let { item(key = "lookup_error") { AiErrorStrip(it.message) { viewModel.dismissPriceLookupError() } } }
        (state.receiptScanAiState as? AiTaskState.Error)?.let { item(key = "receipt_error") { AiErrorStrip(it.message) { viewModel.dismissReceiptError() } } }
        if (!isOnline) item(key = "offline") {
            Text("No signal. Your saved prices still work.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        if (oldOnQuote > 0 && lookingUp == null && searchQuery.isBlank()) item(key = "old_prices") {
            Button(
                onClick = { state.activeEstimate?.let { viewModel.refreshQuotePrices(it.id) } },
                enabled = scanning == null && isOnline,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("batch_refresh_prices_button")
            ) {
                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("Update old prices on the open job ($oldOnQuote)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            }
        }

        item(key = "count") {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    val all = filteredItems.size == state.priceBook.size
                    Text(
                        if (all) "Your items (${filteredItems.size})" else "Found ${filteredItems.size} of ${state.priceBook.size}",
                        style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.testTag("pricebook_count")
                    )
                    if (all) Text("Tap one to change it.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                OutlinedButton(onClick = { showAddDialog = true }, shape = MaterialTheme.shapes.medium, modifier = Modifier.heightIn(min = 48.dp).testTag("add_pricebook_item_button")) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.pricebook_add_item), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                }
            }
        }

        items(filteredItems, key = { it.lowes_item_number }) { item ->
            PriceBookItemRow(item = item, isStale = item.isStale(now), checkNumber = NumberCheck.unchecked(item, numberMarks), onOpen = { editingItem = item })
        }
        item { Spacer(Modifier.height(16.dp)) }
    }

    if (showAddDialog) {
        PriceBookItemPage(
            initial = null,
            // What was searched for and not found is most likely what's being added
            startName = if (filteredItems.isEmpty()) searchQuery.trim() else "",
            onDismiss = { showAddDialog = false },
            onSave = { newItem, _ ->
                viewModel.upsertPriceBookItem(newItem)
                showAddDialog = false
            }
        )
    }

    editingItem?.let { item ->
        PriceBookItemPage(
            initial = item,
            onDelete = if (isAdmin) ({ editingItem = null; pendingDeleteItem = item }) else null,
            onDismiss = { editingItem = null },
            onSave = { updated, previousId ->
                viewModel.upsertPriceBookItem(updated, previousItemId = previousId)
                editingItem = null
            }
        )
    }

    if (isAdmin) {
        pendingDeleteItem?.let { item ->
            DeleteConfirmationDialog(
                entityLabel = "Price Book Item",
                itemName = "${item.itemName} (${item.displayBadge})",
                consequenceDetail = "This removes the item from your shared Company Price Book. Existing estimate line items already saved will not be altered.",
                testTagPrefix = "delete_pricebook_${item.lowes_item_number}",
                onConfirm = {
                    viewModel.deletePriceBookItem(item.lowes_item_number)
                    pendingDeleteItem = null
                },
                onDismiss = { pendingDeleteItem = null }
            )
        }
    }

    state.lastBatchRefreshOutcome?.let { outcome ->
        BatchRefreshResultDialog(
            outcome = outcome,
            onDismiss = { viewModel.dismissBatchRefreshOutcome() }
        )
    }

    state.pendingCsvImport?.let { csvImport ->
        PriceBookCsvImportDialog(
            importState = csvImport,
            onSelectInputMode = { viewModel.selectCsvImportInputMode(it) },
            onPastedTextChange = { viewModel.updatePastedCsvText(it) },
            onPickCsvFile = {
                importCsvLauncher.launch(
                    arrayOf(
                        "text/csv",
                        "text/comma-separated-values",
                        "application/csv",
                        "text/tab-separated-values",
                        "text/plain",
                        "application/vnd.ms-excel"
                    )
                )
            },
            onDownloadTemplate = {
                exportCsvTemplateLauncher.launch("jobsite_price_book_template.csv")
            },
            onParsePastedCsv = { viewModel.parsePastedPriceBookCsv() },
            onBackToInput = { viewModel.returnToCsvImportInput() },
            onUpdateMapping = { viewModel.updateCsvImportMapping(it) },
            onConfirmImport = { viewModel.confirmPriceBookCsvImport() },
            onRetrySync = { viewModel.retryPriceBookCsvCloudSync() },
            onDismiss = { viewModel.dismissPriceBookCsvImport() }
        )
    }

    if (showPriceBookInfoSheet) {
        PriceBookGuideBottomSheet(
            onDismiss = { showPriceBookInfoSheet = false }
        )
    }
}

private fun resolveDocumentDisplayName(context: android.content.Context, uri: Uri): String? = runCatching {
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
        if (cursor.moveToFirst()) {
            val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0) cursor.getString(idx) else null
        } else null
    }
}.getOrNull()

@Composable
internal fun AiErrorStrip(message: String, onDismiss: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Default.ErrorOutline,
                contentDescription = "Error",
                tint = MaterialTheme.colorScheme.onErrorContainer
            )
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = onDismiss) { Text("Dismiss") }
        }
    }
}

/** Every word typed has to be in the name, category or item number, in any order: "stud 2x4" finds "2x4x8 stud". */
internal fun priceBookMatches(item: PriceBookItemEntity, search: String): Boolean {
    val about = "${item.itemName} ${item.category} ${item.displayBadge}".lowercase()
    return search.lowercase().split(' ').all { it.isBlank() || it in about }
}

/** How good this price is, in a few words. */
internal fun priceAge(item: PriceBookItemEntity, isStale: Boolean): String {
    val day = SimpleDateFormat("MMM d, yyyy", Locale.US).format(Date(item.lastUpdated))
    return when {
        item.unitCost <= 0.0 -> "No price yet"
        StarterPriceBook.NEVER_CHECKED in item.sourceNote -> "Price never checked"
        OldPrices.NO_LOWES_PRICE in item.sourceNote -> "Lowe's didn't show a price"
        isStale -> "Old price, from $day"
        else -> "Price from $day"
    }
}

@Composable
private fun PriceBookItemRow(item: PriceBookItemEntity, isStale: Boolean, checkNumber: Boolean, onOpen: () -> Unit) {
    Card(
        onClick = onOpen,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth().testTag("pricebook_item_${item.lowes_item_number}")
    ) {
        Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(item.itemName, style = MaterialTheme.typography.titleSmall)
                Text(
                    priceAge(item, isStale), style = MaterialTheme.typography.bodySmall,
                    color = if (item.unitCost <= 0.0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (!item.isCustomItemId) Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(item.displayBadge, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    CopyItemNumber(item.lowes_item_number)
                }
                if (checkNumber) Text(
                    "Check this item number", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag("pricebook_check_number_${item.lowes_item_number}")
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(EstimateCalculator.formatCurrency(item.unitCost), style = MonoNumberMedium)
                Text("/ ${item.unit}", style = MonoNumberSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

/** One item on its own page: name and price first, then the rest. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PriceBookItemPage(
    initial: PriceBookItemEntity?,
    startName: String = "",
    onDelete: (() -> Unit)? = null,
    onDismiss: () -> Unit,
    onSave: (entity: PriceBookItemEntity, previousItemId: String?) -> Unit
) {
    var itemNumber by remember { mutableStateOf(initial?.lowes_item_number.orEmpty()) }
    var name by remember { mutableStateOf(initial?.itemName ?: startName) }
    var category by remember { mutableStateOf(initial?.category ?: "Framing") }
    var catExpanded by remember { mutableStateOf(false) }
    var unit by remember { mutableStateOf(initial?.unit ?: "each") }
    var unitExpanded by remember { mutableStateOf(false) }
    var unitCost by remember { mutableStateOf(initial?.let { EstimateCalculator.formatDecimal(it.unitCost) }.orEmpty()) }
    var labor by remember { mutableStateOf(initial?.let { EstimateCalculator.formatDecimal(it.defaultLaborHrs) }.orEmpty()) }

    QuoteToolPage(if (initial == null) "Add an item" else "Change this item", onDismiss) {
        OutlinedTextField(
            value = name, onValueChange = { name = it }, label = { Text("Item name") },
            modifier = Modifier.fillMaxWidth().testTag("pricebook_name_input")
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = unitCost, onValueChange = { unitCost = it }, label = { Text("Price") }, prefix = { Text("$") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true,
                modifier = Modifier.weight(1f).testTag("pricebook_price_input")
            )
            ExposedDropdownMenuBox(expanded = unitExpanded, onExpandedChange = { unitExpanded = it }, modifier = Modifier.weight(1f)) {
                OutlinedTextField(
                    value = unit, onValueChange = { unit = it }, label = { Text("For one") },
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = unitExpanded) }, singleLine = true,
                    modifier = Modifier.fillMaxWidth().menuAnchor(MenuAnchorType.PrimaryEditable)
                )
                ExposedDropdownMenu(expanded = unitExpanded, onDismissRequest = { unitExpanded = false }) {
                    ConstructionCategories.UNITS.forEach { u -> DropdownMenuItem(text = { Text(u) }, onClick = { unit = u; unitExpanded = false }) }
                }
            }
        }
        OutlinedTextField(
            value = labor, onValueChange = { labor = it }, label = { Text("Labor hours for one") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true, modifier = Modifier.fillMaxWidth(),
            supportingText = if (initial == null || !LaborDefaults.isEstimate(initial)) null else ({ Text("These hours are the app's guess.") })
        )
        ExposedDropdownMenuBox(expanded = catExpanded, onExpandedChange = { catExpanded = it }) {
            OutlinedTextField(
                value = category, onValueChange = {}, readOnly = true, label = { Text("Type of work") },
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = catExpanded) },
                modifier = Modifier.fillMaxWidth().menuAnchor(MenuAnchorType.PrimaryNotEditable)
            )
            ExposedDropdownMenu(expanded = catExpanded, onDismissRequest = { catExpanded = false }) {
                ConstructionCategories.ALL.forEach { cat -> DropdownMenuItem(text = { Text(cat) }, onClick = { category = cat; catExpanded = false }) }
            }
        }
        OutlinedTextField(
            value = itemNumber, onValueChange = { itemNumber = it }, label = { Text("Lowe's item number") },
            supportingText = { Text("Leave it blank if it isn't from Lowe's.") }, singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("pricebook_lowes_item_number_input")
        )
        if (initial != null) Text(
            "Last changed ${SimpleDateFormat("MMM d, yyyy", Locale.US).format(Date(initial.lastUpdated))}. From: ${initial.sourceNote}",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Button(
            onClick = {
                val trimmedName = name.trim().ifBlank { "Custom Material" }
                onSave(
                    PriceBookItemEntity(
                        lowes_item_number = PriceBookIdNormalizer.resolveOrGenerate(raw = itemNumber, seed = "$category|$trimmedName"),
                        itemName = trimmedName,
                        category = category,
                        unit = unit.trim().ifBlank { "each" },
                        unitCost = (unitCost.toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0),
                        defaultLaborHrs = (labor.toDoubleOrNull() ?: 0.0).coerceAtLeast(0.0),
                        lastUpdated = System.currentTimeMillis(),
                        sourceNote = "Manual Entry"
                    ),
                    initial?.lowes_item_number
                )
            },
            enabled = name.isNotBlank(),
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("pricebook_edit_save_button")
        ) { Text(stringResource(R.string.action_save), style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold) }
        if (onDelete != null) TextButton(onClick = onDelete, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("pricebook_delete_button")) {
            Text("Delete this item", color = MaterialTheme.colorScheme.error)
        }
    }
}

@Composable
private fun BatchRefreshResultDialog(
    outcome: BatchRefreshOutcome,
    onDismiss: () -> Unit
) {
    val uriHandler = LocalUriHandler.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                stringResource(
                    if (outcome.wasCanceled) {
                        R.string.pricebook_batch_dialog_title_stopped
                    } else {
                        R.string.pricebook_batch_dialog_title_complete
                    }
                )
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 400.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                val summaryLine = buildString {
                    append("Updated ${outcome.updatedCount} of ${outcome.requestedCount} items")
                    if (outcome.skippedCount > 0) {
                        append(" • ${outcome.skippedCount} skipped")
                    }
                    if (outcome.wasCanceled && outcome.updatedCount > 0) {
                        append(". All refreshed prices were saved to your Price Book.")
                    }
                }
                Text(
                    text = summaryLine,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                outcome.results.forEach { res ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(res.itemName, style = MaterialTheme.typography.labelLarge)
                            if (res.standardSpec.isNotBlank()) {
                                Text(res.standardSpec, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                        Text(
                            text = "${EstimateCalculator.formatCurrency(res.unitCost)}/${res.unit.ifBlank { "ea" }}",
                            style = MonoNumberMedium,
                            color = MaterialTheme.colorScheme.tertiary
                        )
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }

                if (outcome.skippedItems.isNotEmpty()) {
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f),
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "${stringResource(R.string.pricebook_batch_skipped_header)} (${outcome.skippedItems.size})",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                            outcome.skippedItems.forEach { skipped ->
                                Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                    Text(
                                        text = skipped.itemName,
                                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                        color = MaterialTheme.colorScheme.onErrorContainer
                                    )
                                    Text(
                                        text = skipped.reason,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.85f)
                                    )
                                }
                            }
                        }
                    }
                }

                if (outcome.searchQueries.isNotEmpty()) {
                    Text("Search Queries Used", style = MaterialTheme.typography.labelMedium)
                    Text(
                        text = outcome.searchQueries.joinToString(" • "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (outcome.sources.isNotEmpty()) {
                    Text("Retail Sources", style = MaterialTheme.typography.labelMedium)
                    outcome.sources.take(6).forEach { src ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { runCatching { uriHandler.openUri(src.uri) } }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                contentDescription = "Open source link",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(15.dp)
                            )
                            Text(
                                text = src.title,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = onDismiss) { Text(stringResource(R.string.action_close)) }
        }
    )
}

private const val OVERHEAD_CHOICE = "Monthly overhead (not a job)"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ReceiptScanReviewDialog(
    outcome: ReceiptScanOutcome,
    availableEstimates: List<EstimateListSummary>,
    activeEstimateId: Long?,
    syncStatus: ReceiptSyncStatus,
    cloudSyncState: CloudSyncUiState,
    isOnline: Boolean,
    onToggleItem: (Int) -> Unit,
    onLogAsJobExpense: (targetEstimateId: Long?, notes: String, paidAmount: Double) -> Unit,
    onLogAsOverhead: (notes: String, paidAmount: Double) -> Unit,
    onApplyPriceBookOnly: () -> Unit,
    onApplyToEstimateAndPriceBook: () -> Unit,
    onRetryCloudSync: () -> Unit,
    onDismiss: () -> Unit
) {
    val darkTheme = isSystemInDarkTheme()
    val profitContainer = if (darkTheme) ProfitGreenDarkContainer else ProfitGreenContainer
    val profitOnContainer = if (darkTheme) ProfitGreenOnDarkContainer else ProfitGreenOnContainer
    val profitAccent = if (darkTheme) ProfitGreenBright else ProfitGreen

    val selectedCount = outcome.items.count { it.selected }
    val selectedTotal = outcome.selectedTotalAmount
    val hasJobs = !outcome.isPriceList && (availableEstimates.isNotEmpty() || activeEstimateId != null)
    // Keyed on the scan, not the outcome: ticking an item changes the outcome and must not move the receipt to another job
    val scanKey = outcome.photoPath + outcome.vendorName + outcome.receiptDate
    var selectedEstimateId by remember(scanKey, activeEstimateId) {
        mutableStateOf(activeEstimateId ?: availableEstimates.firstOrNull()?.estimate?.id)
    }
    var forOverhead by remember(scanKey) { mutableStateOf(false) }
    var jobPickerExpanded by remember { mutableStateOf(false) }
    // Starts as the scan's own sentence, which is about the whole receipt, so it's dropped once an item is unticked
    var typedNotes by remember(scanKey) { mutableStateOf<String?>(null) }
    val expenseNotes = typedNotes ?: if (selectedCount == outcome.items.size) outcome.summary else ""
    var paidText by remember(outcome) { mutableStateOf(String.format(Locale.US, "%.2f", outcome.selectedPaidAmount)) }
    val paidAmount = paidText.toDoubleOrNull()

    val selectedJobLabel = if (forOverhead) OVERHEAD_CHOICE else remember(selectedEstimateId, availableEstimates) {
        availableEstimates.firstOrNull { it.estimate.id == selectedEstimateId }?.let { summary ->
            val title = summary.estimate.projectTitle.ifBlank { "Untitled Estimate #${summary.estimate.id}" }
            val client = summary.estimate.clientName.trim()
            if (client.isNotBlank()) "$title • $client" else title
        } ?: "Active Estimate"
    }

    val workspaceLabel = cloudSyncState.companyName.trim().ifBlank { "Company" }

    val dialogTitle = when (syncStatus) {
        is ReceiptSyncStatus.Ready -> if (outcome.isPriceList) "Price List: ${outcome.vendorName}" else "Review Receipt: ${outcome.vendorName}"
        is ReceiptSyncStatus.Syncing -> "Syncing Receipt…"
        is ReceiptSyncStatus.SyncedToCloud -> "Receipt Synced"
        is ReceiptSyncStatus.SavedOffline -> "Receipt Saved Offline"
        is ReceiptSyncStatus.SyncError -> "Cloud Sync Attention"
    }

    AlertDialog(
        onDismissRequest = {
            if (syncStatus !is ReceiptSyncStatus.Syncing) {
                onDismiss()
            }
        },
        title = { Text(dialogTitle) },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 440.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                when (syncStatus) {
                    is ReceiptSyncStatus.Ready -> {
                        // Workspace Sync Readiness Indicator Strip
                        Surface(
                            color = if (isOnline && cloudSyncState.companyId.isNotBlank()) {
                                profitContainer.copy(alpha = 0.85f)
                            } else {
                                MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f)
                            },
                            border = BorderStroke(
                                1.dp,
                                if (isOnline && cloudSyncState.companyId.isNotBlank()) {
                                    profitAccent.copy(alpha = 0.45f)
                                } else {
                                    MaterialTheme.colorScheme.outlineVariant
                                }
                            ),
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("receipt_sync_readiness_banner")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = if (isOnline && cloudSyncState.companyId.isNotBlank()) {
                                        Icons.Default.CloudUpload
                                    } else {
                                        Icons.Default.CloudOff
                                    },
                                    contentDescription = if (isOnline) "Ready to sync to company workspace" else "Offline mode",
                                    tint = if (isOnline && cloudSyncState.companyId.isNotBlank()) {
                                        profitOnContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSecondaryContainer
                                    },
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = if (isOnline && cloudSyncState.companyId.isNotBlank()) {
                                        "Ready to upload to $workspaceLabel Firestore workspace & apply to project cost basis"
                                    } else {
                                        "Offline — will apply to project cost basis locally & auto-sync to $workspaceLabel when online"
                                    },
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                                    color = if (isOnline && cloudSyncState.companyId.isNotBlank()) {
                                        profitOnContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSecondaryContainer
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }

                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f),
                            shape = MaterialTheme.shapes.medium,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = if (outcome.isPriceList) "Selected Total" else "Ticked Items, Before Discount & Tax",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer
                                    )
                                    Text(
                                        text = buildString {
                                            append("$selectedCount of ${outcome.items.size} item(s)")
                                            if (outcome.receiptDate.isNotBlank()) append(" • ${outcome.receiptDate}")
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f)
                                    )
                                }
                                Text(
                                    text = EstimateCalculator.formatCurrency(selectedTotal),
                                    style = MonoNumberMedium.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.testTag("receipt_review_selected_total")
                                )
                            }
                        }

                        if (hasJobs) {
                            OutlinedTextField(
                                value = paidText,
                                onValueChange = { next ->
                                    if (next.isEmpty() || next.matches(Regex("^\\d*\\.?\\d{0,2}$"))) paidText = next
                                },
                                label = { Text("What you paid ($)") },
                                supportingText = {
                                    Text(
                                        when {
                                            outcome.paidTotal <= 0.0 -> "Couldn't read the total, so this is the items added up. Check it against the receipt."
                                            selectedCount < outcome.items.size -> "The ticked items' share of the ${EstimateCalculator.formatCurrency(outcome.paidTotal)} on the receipt."
                                            else -> "The receipt's total, after any discount and with tax."
                                        }
                                    )
                                },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("receipt_paid_input")
                            )
                        }

                        if (!outcome.isPriceList && availableEstimates.isNotEmpty()) {
                            ExposedDropdownMenuBox(
                                expanded = jobPickerExpanded,
                                onExpandedChange = { jobPickerExpanded = it }
                            ) {
                                OutlinedTextField(
                                    value = selectedJobLabel,
                                    onValueChange = {},
                                    readOnly = true,
                                    label = { Text("Track Expense Under Job") },
                                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = jobPickerExpanded) },
                                    singleLine = true,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                                        .testTag("receipt_job_picker_field")
                                )
                                ExposedDropdownMenu(
                                    expanded = jobPickerExpanded,
                                    onDismissRequest = { jobPickerExpanded = false }
                                ) {
                                    availableEstimates.forEach { summary ->
                                        val title = summary.estimate.projectTitle.ifBlank { "Untitled Estimate #${summary.estimate.id}" }
                                        val client = summary.estimate.clientName.trim()
                                        val label = if (client.isNotBlank()) "$title • $client" else title
                                        DropdownMenuItem(
                                            text = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                            onClick = {
                                                selectedEstimateId = summary.estimate.id
                                                forOverhead = false
                                                jobPickerExpanded = false
                                            }
                                        )
                                    }
                                    if (cloudSyncState.isAdmin) {
                                        DropdownMenuItem(
                                            text = { Text(OVERHEAD_CHOICE) },
                                            onClick = {
                                                forOverhead = true
                                                jobPickerExpanded = false
                                            },
                                            modifier = Modifier.testTag("receipt_overhead_choice")
                                        )
                                    }
                                }
                            }

                            OutlinedTextField(
                                value = expenseNotes,
                                onValueChange = { typedNotes = it },
                                label = { Text("What it was for") },
                                placeholder = { Text("Lumber and screws for the deck frame") },
                                supportingText = { Text("Goes in the daily log so the office knows. Fix it if it's wrong.") },
                                maxLines = 4,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("receipt_expense_notes_input")
                            )
                        }

                        if (!outcome.isPriceList) Text(
                            text = "Tip: \"Log as Job Expense\" records actual spend and updates your Price Book without changing the client Proposal.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        outcome.items.forEachIndexed { idx, item ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onToggleItem(idx) }
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = item.selected,
                                    onCheckedChange = { onToggleItem(idx) }
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(item.itemName, style = MaterialTheme.typography.labelLarge)
                                    val badge = PriceBookIdNormalizer.displayBadge(item.lowesItemNumber)
                                    Text(
                                        text = if (item.matchedExistingItemId != null) {
                                            "Updates ${PriceBookIdNormalizer.displayBadge(item.matchedExistingItemId)} • Qty ${EstimateCalculator.formatDecimal(item.qty)} ${item.unit}"
                                        } else {
                                            "New $badge • ${item.category} • Qty ${EstimateCalculator.formatDecimal(item.qty)} ${item.unit}"
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    if (item.plainWords.isNotBlank()) Text(item.plainWords, style = MaterialTheme.typography.bodySmall)
                                }
                                Text(
                                    text = EstimateCalculator.formatCurrency(item.unitCost),
                                    style = MonoNumberMedium
                                )
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        }
                    }

                    is ReceiptSyncStatus.Syncing -> {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            shape = MaterialTheme.shapes.large,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("receipt_sync_progress_panel")
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(22.dp),
                                        strokeWidth = 2.5.dp,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = syncStatus.actionLabel,
                                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                                        )
                                        Text(
                                            text = "${outcome.vendorName} • ${EstimateCalculator.formatCurrency(syncStatus.amount)}",
                                            style = MonoNumberSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }

                                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())

                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))

                                ReceiptSyncChecklistRow(
                                    title = stringResource(R.string.receipt_sync_cost_basis_applied),
                                    detail = if (syncStatus.costBasisApplied) {
                                        "Recorded on ${syncStatus.targetJobTitle} & updated Price Book"
                                    } else {
                                        "Applying to ${syncStatus.targetJobTitle}…"
                                    },
                                    isComplete = syncStatus.costBasisApplied,
                                    isInProgress = !syncStatus.costBasisApplied,
                                    accentColor = profitAccent
                                )

                                ReceiptSyncChecklistRow(
                                    title = "Company Firestore Workspace",
                                    detail = syncStatus.stageLabel,
                                    isComplete = false,
                                    isInProgress = syncStatus.costBasisApplied,
                                    accentColor = profitAccent
                                )
                            }
                        }
                    }

                    is ReceiptSyncStatus.SyncedToCloud -> {
                        val syncedTime = remember(syncStatus.syncedAtMs) {
                            SimpleDateFormat("h:mm:ss a", Locale.US).format(Date(syncStatus.syncedAtMs))
                        }
                        Surface(
                            color = profitContainer,
                            border = BorderStroke(1.dp, profitAccent.copy(alpha = 0.6f)),
                            shape = MaterialTheme.shapes.large,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("receipt_sync_confirmed_banner")
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .size(40.dp)
                                            .clip(CircleShape)
                                            .background(profitAccent.copy(alpha = 0.18f))
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.CloudDone,
                                            contentDescription = stringResource(R.string.receipt_sync_uploaded_title),
                                            tint = profitAccent,
                                            modifier = Modifier.size(22.dp)
                                        )
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = stringResource(R.string.receipt_sync_uploaded_title),
                                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                            color = profitOnContainer
                                        )
                                        Text(
                                            text = "${syncStatus.companyName} Firestore • Synced at $syncedTime",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = profitOnContainer.copy(alpha = 0.85f)
                                        )
                                    }
                                }

                                Surface(
                                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                                    shape = MaterialTheme.shapes.medium,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        ReceiptSyncChecklistRow(
                                            title = "Uploaded to ${syncStatus.companyName} Workspace",
                                            detail = "Live in Cloud Firestore for your linked team",
                                            isComplete = true,
                                            isInProgress = false,
                                            accentColor = profitAccent
                                        )

                                        val costBasisTitle = when {
                                            syncStatus.appliedToCostBasis -> stringResource(R.string.receipt_sync_cost_basis_applied)
                                            syncStatus.addedToEstimateQuote -> "Added to Estimate Quote"
                                            else -> "Shared Price Book Updated"
                                        }
                                        val costBasisDetail = when {
                                            syncStatus.appliedToCostBasis -> "${EstimateCalculator.formatCurrency(syncStatus.amount)} from ${syncStatus.vendorName} logged on ${syncStatus.targetJobTitle} • Client Proposal unchanged"
                                            syncStatus.addedToEstimateQuote -> "${EstimateCalculator.formatCurrency(syncStatus.amount)} added to ${syncStatus.targetJobTitle}"
                                            else -> "Vendor pricing from ${syncStatus.vendorName} synced across workspace"
                                        }
                                        ReceiptSyncChecklistRow(
                                            title = costBasisTitle,
                                            detail = costBasisDetail,
                                            isComplete = true,
                                            isInProgress = false,
                                            accentColor = profitAccent
                                        )

                                        if (syncStatus.priceBookUpdatedCount > 0) {
                                            ReceiptSyncChecklistRow(
                                                title = "Updated ${syncStatus.priceBookUpdatedCount} Shared Price Book Item(s)",
                                                detail = "Fresh unit costs immediately available to all crew members",
                                                isComplete = true,
                                                isInProgress = false,
                                                accentColor = profitAccent
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    is ReceiptSyncStatus.SavedOffline -> {
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.75f),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            shape = MaterialTheme.shapes.large,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("receipt_sync_offline_banner")
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .size(40.dp)
                                            .clip(CircleShape)
                                            .background(MaterialTheme.colorScheme.surface)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.CloudOff,
                                            contentDescription = stringResource(R.string.receipt_sync_offline_title),
                                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                            modifier = Modifier.size(22.dp)
                                        )
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = stringResource(R.string.receipt_sync_offline_title),
                                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                            color = MaterialTheme.colorScheme.onSecondaryContainer
                                        )
                                        Text(
                                            text = "Will auto-upload to ${syncStatus.companyName} Firestore once online",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f)
                                        )
                                    }
                                }

                                Surface(
                                    color = MaterialTheme.colorScheme.surface,
                                    shape = MaterialTheme.shapes.medium,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(12.dp),
                                        verticalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        ReceiptSyncChecklistRow(
                                            title = if (syncStatus.appliedToCostBasis) {
                                                "Applied to Project Cost Basis Locally"
                                            } else if (syncStatus.addedToEstimateQuote) {
                                                "Added to Estimate Quote Locally"
                                            } else {
                                                "Saved to Local Price Book"
                                            },
                                            detail = "${EstimateCalculator.formatCurrency(syncStatus.amount)} from ${syncStatus.vendorName} • ${syncStatus.targetJobTitle}",
                                            isComplete = true,
                                            isInProgress = false,
                                            accentColor = profitAccent
                                        )
                                        ReceiptSyncChecklistRow(
                                            title = "Queued for ${syncStatus.companyName} Firestore Sync",
                                            detail = "Pending network connection — safe to continue working offline",
                                            isComplete = false,
                                            isInProgress = false,
                                            accentColor = profitAccent
                                        )
                                    }
                                }
                            }
                        }
                    }

                    is ReceiptSyncStatus.SyncError -> {
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.6f)),
                            shape = MaterialTheme.shapes.large,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("receipt_sync_error_banner")
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.ErrorOutline,
                                        contentDescription = "Cloud sync error",
                                        tint = MaterialTheme.colorScheme.onErrorContainer,
                                        modifier = Modifier.size(24.dp)
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "Saved Locally • Cloud Upload Pending",
                                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                            color = MaterialTheme.colorScheme.onErrorContainer
                                        )
                                        Text(
                                            text = "${EstimateCalculator.formatCurrency(syncStatus.amount)} from ${syncStatus.vendorName} was applied to ${syncStatus.targetJobTitle}.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.9f)
                                        )
                                    }
                                }
                                Text(
                                    text = syncStatus.message,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            when (syncStatus) {
                is ReceiptSyncStatus.Ready -> {
                    if (hasJobs && forOverhead) {
                        Button(
                            onClick = { paidAmount?.let { onLogAsOverhead(expenseNotes, it) } },
                            enabled = selectedCount > 0 && paidAmount != null,
                            modifier = Modifier.testTag("receipt_log_overhead_button")
                        ) {
                            Text("Save as Overhead (${EstimateCalculator.formatCurrency(paidAmount ?: 0.0)})")
                        }
                    } else if (hasJobs) {
                        Column(
                            horizontalAlignment = Alignment.End,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = { paidAmount?.let { onLogAsJobExpense(selectedEstimateId, expenseNotes, it) } },
                                enabled = selectedCount > 0 && paidAmount != null,
                                modifier = Modifier.testTag("receipt_log_job_expense_button")
                            ) {
                                Text("${stringResource(R.string.receipt_review_log_job_expense)} (${EstimateCalculator.formatCurrency(paidAmount ?: 0.0)})")
                            }
                            FilledTonalButton(
                                onClick = onApplyToEstimateAndPriceBook,
                                enabled = selectedCount > 0,
                                modifier = Modifier.testTag("receipt_apply_to_estimate_button")
                            ) {
                                Text("${stringResource(R.string.receipt_review_add_to_estimate)} ($selectedCount)")
                            }
                            OutlinedButton(
                                onClick = onApplyPriceBookOnly,
                                enabled = selectedCount > 0,
                                modifier = Modifier.testTag("receipt_apply_pricebook_only_button")
                            ) {
                                Text("${stringResource(R.string.receipt_review_update_price_book)} ($selectedCount)")
                            }
                        }
                    } else {
                        Button(
                            onClick = onApplyPriceBookOnly,
                            enabled = selectedCount > 0,
                            modifier = Modifier.testTag("receipt_apply_pricebook_only_button")
                        ) {
                            Text("Update $selectedCount Item(s)")
                        }
                    }
                }

                is ReceiptSyncStatus.Syncing -> {
                    Button(
                        onClick = {},
                        enabled = false,
                        modifier = Modifier.testTag("receipt_syncing_button")
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Syncing…")
                    }
                }

                is ReceiptSyncStatus.SyncedToCloud,
                is ReceiptSyncStatus.SavedOffline -> {
                    Button(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("receipt_sync_done_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.CheckCircle,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.receipt_sync_done))
                    }
                }

                is ReceiptSyncStatus.SyncError -> {
                    Button(
                        onClick = onRetryCloudSync,
                        modifier = Modifier.testTag("receipt_sync_retry_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.receipt_sync_retry))
                    }
                }
            }
        },
        dismissButton = {
            when (syncStatus) {
                is ReceiptSyncStatus.Ready -> {
                    TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
                }
                is ReceiptSyncStatus.SyncError -> {
                    TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_close)) }
                }
                is ReceiptSyncStatus.Syncing,
                is ReceiptSyncStatus.SyncedToCloud,
                is ReceiptSyncStatus.SavedOffline -> Unit
            }
        }
    )
}

@Composable
private fun ReceiptSyncChecklistRow(
    title: String,
    detail: String,
    isComplete: Boolean,
    isInProgress: Boolean,
    accentColor: androidx.compose.ui.graphics.Color
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .padding(top = 2.dp)
                .size(20.dp)
        ) {
            when {
                isComplete -> Icon(
                    imageVector = Icons.Default.CheckCircle,
                    contentDescription = "Completed",
                    tint = accentColor,
                    modifier = Modifier.size(20.dp)
                )
                isInProgress -> CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.primary
                )
                else -> Icon(
                    imageVector = Icons.Default.CloudOff,
                    contentDescription = "Pending",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = detail,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
