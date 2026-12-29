package com.example.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.AiItemLookupResult
import com.example.data.ConstructionCategories
import com.example.data.PriceBookItemEntity
import com.example.data.EstimateLineItemEntity
import com.example.domain.EstimateCalculator
import com.example.domain.ItemList
import com.example.domain.OldPrices
import com.example.ui.theme.MonoNumberMedium
import com.example.ui.theme.MonoNumberSmall
import java.util.Locale

private enum class AddLineItemMode {
    PRICE_BOOK,
    AI_FIND,
    CUSTOM
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddLineItemBottomSheet(
    priceBook: List<PriceBookItemEntity>,
    onAddFromPriceBook: (item: PriceBookItemEntity, qty: Double) -> Unit,
    onAddCustomItem: (
        category: String,
        itemName: String,
        qty: Double,
        unit: String,
        unitCost: Double,
        laborHours: Double,
        alsoSaveToPriceBook: Boolean
    ) -> Unit,
    onDismiss: () -> Unit,
    onAiFind: (suspend (query: String, onProgress: (String) -> Unit) -> AiItemLookupResult)? = null,
    onAddAiItem: ((result: AiItemLookupResult, qty: Double, laborHours: Double, alsoSaveToPriceBook: Boolean) -> Unit)? = null,
    onAiFindList: (suspend (entries: List<ItemList.Entry>, onProgress: (String) -> Unit) -> Unit)? = null
) {
    val aiFindEnabled = onAiFind != null && onAddAiItem != null
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedMode by remember {
        mutableStateOf(
            if (priceBook.isNotEmpty()) AddLineItemMode.PRICE_BOOK else AddLineItemMode.CUSTOM
        )
    }

    // Price Book Mode State
    var pbSearchQuery by remember { mutableStateOf("") }
    var selectedPbItem by remember { mutableStateOf<PriceBookItemEntity?>(null) }
    var pbQtyText by remember { mutableStateOf("1") }

    // AI Find: carries the Price Book search over when the user jumps to it
    var aiFindSeed by remember { mutableStateOf("") }

    // Custom One-Off Mode State
    var customName by remember { mutableStateOf("") }
    var customCategory by remember { mutableStateOf(ConstructionCategories.ALL.first()) }
    var customCategoryExpanded by remember { mutableStateOf(false) }
    var customQtyText by remember { mutableStateOf("1") }
    var customUnit by remember { mutableStateOf("each") }
    var customUnitExpanded by remember { mutableStateOf(false) }
    var customCostText by remember { mutableStateOf("") }
    var customLaborText by remember { mutableStateOf("") }
    var alsoSaveToPriceBook by remember { mutableStateOf(false) }

    val filteredPriceBook = remember(priceBook, pbSearchQuery) {
        val q = pbSearchQuery.trim().lowercase(Locale.US)
        if (q.isEmpty()) {
            priceBook.take(40)
        } else {
            priceBook.filter { pb ->
                pb.lowes_item_number.lowercase(Locale.US).contains(q) ||
                    pb.itemName.lowercase(Locale.US).contains(q) ||
                    pb.category.lowercase(Locale.US).contains(q) ||
                    pb.displayBadge.lowercase(Locale.US).contains(q)
            }.take(40)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        modifier = Modifier.testTag("add_line_item_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 16.dp)
                .padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.estimate_add_item_sheet_title),
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                )
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("add_line_item_sheet_close")
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = stringResource(R.string.action_close)
                    )
                }
            }

            // Mode Switcher
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                SegmentedButton(
                    selected = selectedMode == AddLineItemMode.PRICE_BOOK,
                    onClick = { selectedMode = AddLineItemMode.PRICE_BOOK },
                    shape = SegmentedButtonDefaults.itemShape(index = 0, count = if (aiFindEnabled) 3 else 2),
                    modifier = Modifier.testTag("add_item_mode_pricebook")
                ) {
                    Text(
                        text = stringResource(R.string.estimate_add_mode_price_book),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (aiFindEnabled) {
                    SegmentedButton(
                        selected = selectedMode == AddLineItemMode.AI_FIND,
                        onClick = {
                            aiFindSeed = pbSearchQuery.trim()
                            selectedMode = AddLineItemMode.AI_FIND
                        },
                        shape = SegmentedButtonDefaults.itemShape(index = 1, count = 3),
                        modifier = Modifier.testTag("add_item_mode_ai_find")
                    ) {
                        Text(
                            text = stringResource(R.string.estimate_add_mode_ai_find),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                SegmentedButton(
                    selected = selectedMode == AddLineItemMode.CUSTOM,
                    onClick = { selectedMode = AddLineItemMode.CUSTOM },
                    shape = SegmentedButtonDefaults.itemShape(
                        index = if (aiFindEnabled) 2 else 1,
                        count = if (aiFindEnabled) 3 else 2
                    ),
                    modifier = Modifier.testTag("add_item_mode_custom")
                ) {
                    Text(
                        text = stringResource(R.string.estimate_add_mode_custom),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (selectedMode == AddLineItemMode.PRICE_BOOK) {
                // Search by Lowe's #, name, or category
                OutlinedTextField(
                    value = pbSearchQuery,
                    onValueChange = { pbSearchQuery = it },
                    placeholder = { Text(stringResource(R.string.estimate_add_pb_search_hint)) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.Search,
                            contentDescription = null
                        )
                    },
                    trailingIcon = {
                        if (pbSearchQuery.isNotEmpty()) {
                            IconButton(onClick = { pbSearchQuery = "" }) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Clear search"
                                )
                            }
                        }
                    },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("add_item_pb_search_input")
                )

                if (filteredPriceBook.isEmpty()) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Inventory2,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(28.dp)
                            )
                            Text(
                                text = stringResource(R.string.estimate_add_pb_empty),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (aiFindEnabled && pbSearchQuery.isNotBlank()) {
                                Button(
                                    onClick = {
                                        aiFindSeed = pbSearchQuery.trim()
                                        selectedMode = AddLineItemMode.AI_FIND
                                    },
                                    shape = MaterialTheme.shapes.medium,
                                    modifier = Modifier.testTag("add_item_pb_try_ai_find")
                                ) {
                                    Text("Find \"${pbSearchQuery.trim()}\" at Lowe's", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 240.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(filteredPriceBook, key = { it.lowes_item_number }) { pb ->
                            val isSelected = selectedPbItem?.lowes_item_number == pb.lowes_item_number
                            Surface(
                                color = if (isSelected) {
                                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.75f)
                                } else {
                                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                                },
                                border = BorderStroke(
                                    width = if (isSelected) 1.5.dp else 1.dp,
                                    color = if (isSelected) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.outlineVariant
                                    }
                                ),
                                shape = MaterialTheme.shapes.medium,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        selectedPbItem = pb
                                        if ((pbQtyText.toDoubleOrNull() ?: 0.0) <= 0.0) {
                                            pbQtyText = "1"
                                        }
                                    }
                                    .testTag("add_item_pb_row_${pb.lowes_item_number}")
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            if (isSelected) {
                                                Icon(
                                                    imageVector = Icons.Default.CheckCircle,
                                                    contentDescription = "Selected",
                                                    tint = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            }
                                            Text(
                                                text = pb.itemName,
                                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                        Text(
                                            text = "${pb.displayBadge} • ${pb.category}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = "${EstimateCalculator.formatCurrency(pb.unitCost)}/${pb.unit.ifBlank { "ea" }}",
                                        style = MonoNumberSmall.copy(fontWeight = FontWeight.Bold),
                                        color = if (pb.unitCost > 0.0) {
                                            MaterialTheme.colorScheme.tertiary
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        }
                                    )
                                }
                            }
                        }
                    }
                }

                // Selected Price Book Item Quantity & Add Strip
                selectedPbItem?.let { chosen ->
                    val parsedQty = pbQtyText.toDoubleOrNull()?.takeIf { it > 0.0 } ?: 0.0
                    val previewSubtotal = parsedQty * chosen.unitCost.coerceAtLeast(0.0)
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f),
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = chosen.itemName,
                                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${chosen.displayBadge} • ${EstimateCalculator.formatCurrency(chosen.unitCost)} / ${chosen.unit.ifBlank { "ea" }}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Text(
                                    text = EstimateCalculator.formatCurrency(previewSubtotal),
                                    style = MonoNumberMedium.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                IconButton(
                                    onClick = {
                                        val next = ((pbQtyText.toDoubleOrNull() ?: 1.0) - 1.0).coerceAtLeast(1.0)
                                        pbQtyText = formatCompactQty(next)
                                    },
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("add_item_pb_qty_minus")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Remove,
                                        contentDescription = "Decrease quantity"
                                    )
                                }

                                OutlinedTextField(
                                    value = pbQtyText,
                                    onValueChange = { pbQtyText = it },
                                    label = { Text("Qty (${chosen.unit.ifBlank { "each" }})") },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("add_item_pb_qty_input")
                                )

                                IconButton(
                                    onClick = {
                                        val next = (pbQtyText.toDoubleOrNull() ?: 0.0) + 1.0
                                        pbQtyText = formatCompactQty(next)
                                    },
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("add_item_pb_qty_plus")
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Add,
                                        contentDescription = "Increase quantity"
                                    )
                                }
                            }

                            Button(
                                onClick = {
                                    val finalQty = pbQtyText.toDoubleOrNull()?.takeIf { it > 0.0 } ?: return@Button
                                    onAddFromPriceBook(chosen, finalQty)
                                },
                                enabled = parsedQty > 0.0,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary
                                ),
                                shape = MaterialTheme.shapes.medium,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("add_item_pb_confirm_button")
                            ) {
                                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = stringResource(R.string.estimate_add_to_quote_cta),
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            } else if (selectedMode == AddLineItemMode.AI_FIND && onAiFind != null && onAddAiItem != null) {
                AiFindItemSection(
                    initialQuery = aiFindSeed,
                    onFind = onAiFind,
                    onAdd = onAddAiItem,
                    onFindList = onAiFindList,
                    priceBook = priceBook
                )
            } else {
                // Custom One-Off Item Mode
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedTextField(
                        value = customName,
                        onValueChange = { customName = it },
                        label = { Text("Item Name") },
                        placeholder = { Text("e.g., 5-Gal All-Purpose Joint Compound") },
                        singleLine = true,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("add_custom_item_name_input")
                    )

                    ExposedDropdownMenuBox(
                        expanded = customCategoryExpanded,
                        onExpandedChange = { customCategoryExpanded = it }
                    ) {
                        OutlinedTextField(
                            value = customCategory,
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("Category") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = customCategoryExpanded) },
                            modifier = Modifier
                                .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                                .fillMaxWidth()
                                .testTag("add_custom_item_category_field")
                        )
                        ExposedDropdownMenu(
                            expanded = customCategoryExpanded,
                            onDismissRequest = { customCategoryExpanded = false }
                        ) {
                            ConstructionCategories.ALL.forEach { cat ->
                                DropdownMenuItem(
                                    text = { Text(cat) },
                                    onClick = {
                                        customCategory = cat
                                        customCategoryExpanded = false
                                    }
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = customQtyText,
                            onValueChange = { customQtyText = it },
                            label = { Text("Quantity") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("add_custom_item_qty_input")
                        )

                        ExposedDropdownMenuBox(
                            expanded = customUnitExpanded,
                            onExpandedChange = { customUnitExpanded = it },
                            modifier = Modifier.weight(1f)
                        ) {
                            OutlinedTextField(
                                value = customUnit,
                                onValueChange = { customUnit = it },
                                label = { Text("Unit") },
                                singleLine = true,
                                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = customUnitExpanded) },
                                modifier = Modifier
                                    .menuAnchor(MenuAnchorType.PrimaryEditable)
                                    .fillMaxWidth()
                                    .testTag("add_custom_item_unit_input")
                            )
                            ExposedDropdownMenu(
                                expanded = customUnitExpanded,
                                onDismissRequest = { customUnitExpanded = false }
                            ) {
                                ConstructionCategories.UNITS.forEach { u ->
                                    DropdownMenuItem(
                                        text = { Text(u) },
                                        onClick = {
                                            customUnit = u
                                            customUnitExpanded = false
                                        }
                                    )
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val noPrice = customName.isNotBlank() && OldPrices.missing(
                            EstimateLineItemEntity(
                                estimateId = 0, category = customCategory, itemName = customName, qty = 1.0, unit = customUnit, wastePct = 0.0,
                                unitMaterialCost = customCostText.toDoubleOrNull() ?: 0.0, laborHours = customLaborText.toDoubleOrNull() ?: 0.0
                            )
                        ) != null
                        OutlinedTextField(
                            value = customCostText,
                            onValueChange = { customCostText = it },
                            label = { Text("Material Cost ($)") },
                            supportingText = {
                                if (noPrice) Text("No price yet, goes on at \$0", color = MaterialTheme.colorScheme.error) else Text("Per unit, before markup")
                            },
                            placeholder = { Text("0.00") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("add_custom_item_cost_input")
                        )

                        OutlinedTextField(
                            value = customLaborText,
                            onValueChange = { customLaborText = it },
                            label = { Text("Labor Hours") },
                            supportingText = { Text("Total for this line") },
                            placeholder = { Text("0.0") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("add_custom_item_labor_input")
                        )
                    }

                    // Optional Toggle: Also save to Company Price Book
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { alsoSaveToPriceBook = !alsoSaveToPriceBook }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.estimate_add_custom_save_to_pb),
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
                                )
                                Text(
                                    text = "Saves material & unit price for future quotes across your crew",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Spacer(Modifier.width(8.dp))
                            Switch(
                                checked = alsoSaveToPriceBook,
                                onCheckedChange = { alsoSaveToPriceBook = it },
                                modifier = Modifier.testTag("add_custom_save_pricebook_switch")
                            )
                        }
                    }

                    val parsedCustomQty = customQtyText.toDoubleOrNull()?.takeIf { it > 0.0 } ?: 0.0
                    val canSubmitCustom = customName.trim().isNotBlank() && parsedCustomQty > 0.0

                    Button(
                        onClick = {
                            if (!canSubmitCustom) return@Button
                            onAddCustomItem(
                                customCategory,
                                customName.trim(),
                                parsedCustomQty,
                                customUnit.trim().ifBlank { "each" },
                                customCostText.toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0,
                                customLaborText.toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0,
                                alsoSaveToPriceBook
                            )
                        },
                        enabled = canSubmitCustom,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        shape = MaterialTheme.shapes.medium,
                        contentPadding = PaddingValues(vertical = 12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("add_custom_item_confirm_button")
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.estimate_add_to_quote_cta),
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}

private fun formatCompactQty(value: Double): String {
    return if (value % 1.0 == 0.0) {
        value.toLong().toString()
    } else {
        String.format(Locale.US, "%.2f", value).trimEnd('0').trimEnd('.')
    }
}
