package com.example.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.ConstructionCategories
import com.example.data.EstimateLineItemEntity
import com.example.data.PriceBookItemEntity
import com.example.domain.BarcodeMaterialParser
import com.example.domain.EstimateCalculator
import com.example.domain.OldPrices
import com.example.domain.PriceBookMatcher

/** One line typed in by hand, as it was typed. */
data class TypedItem(
    val name: String,
    val category: String,
    val qty: Double,
    val unit: String,
    val wastePct: Double,
    val unitCost: Double,
    val laborHours: Double,
    val itemNumber: String,
    val saveToPriceBook: Boolean
)

/** A blank line to fill in. The type of work and the waste fill themselves in from the name until he picks his own. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TypeItemPage(startName: String, priceBook: List<PriceBookItemEntity>, onAdd: (TypedItem) -> Unit, onClose: () -> Unit) {
    var name by remember { mutableStateOf(startName) }
    var qtyText by remember { mutableStateOf("") }
    var unit by remember { mutableStateOf("each") }
    var unitOpen by remember { mutableStateOf(false) }
    var priceText by remember { mutableStateOf("") }
    var laborText by remember { mutableStateOf("") }
    var pickedCategory by remember { mutableStateOf<String?>(null) }
    var categoryOpen by remember { mutableStateOf(false) }
    var typedWaste by remember { mutableStateOf<String?>(null) }
    var number by remember { mutableStateOf("") }
    var saveToBook by remember { mutableStateOf(false) }

    val category = pickedCategory ?: BarcodeMaterialParser.normalizeCategory("", name)
    val wasteText = typedWaste ?: EstimateCalculator.formatDecimal(ConstructionCategories.defaultWastePct(category, unit, name))
    val qty = qtyText.toDoubleOrNull()?.takeIf { it > 0.0 }
    val price = priceText.toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0
    val labor = laborText.toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0
    val inBook = remember(number, priceBook) { PriceBookMatcher.findByNumber(number, priceBook) }
    val noPrice = name.isNotBlank() && OldPrices.missing(
        EstimateLineItemEntity(estimateId = 0, category = category, itemName = name, qty = 1.0, unit = unit, wastePct = 0.0, unitMaterialCost = price, laborHours = labor)
    ) != null
    val numbers = KeyboardOptions(keyboardType = KeyboardType.Decimal)

    QuoteToolPage("Type an item in", onClose) {
        OutlinedTextField(
            value = name, onValueChange = { name = it }, label = { Text("Item name") }, placeholder = { Text("Vinyl plank flooring") },
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
            modifier = Modifier.fillMaxWidth().testTag("type_item_name")
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = qtyText, onValueChange = { qtyText = it }, label = { Text("How many") }, singleLine = true, keyboardOptions = numbers,
                modifier = Modifier.weight(1f).testTag("type_item_qty")
            )
            ExposedDropdownMenuBox(expanded = unitOpen, onExpandedChange = { unitOpen = it }, modifier = Modifier.weight(1f)) {
                OutlinedTextField(
                    value = unit, onValueChange = { unit = it }, label = { Text("Unit") }, singleLine = true,
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = unitOpen) },
                    modifier = Modifier.fillMaxWidth().menuAnchor(MenuAnchorType.PrimaryEditable).testTag("type_item_unit")
                )
                ExposedDropdownMenu(expanded = unitOpen, onDismissRequest = { unitOpen = false }) {
                    ConstructionCategories.UNITS.forEach { u -> DropdownMenuItem(text = { Text(u) }, onClick = { unit = u; unitOpen = false }) }
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = priceText, onValueChange = { priceText = it }, label = { Text("Price for one") }, prefix = { Text("$") }, singleLine = true, keyboardOptions = numbers,
                supportingText = { if (noPrice) Text("No price yet, goes on at $0", color = MaterialTheme.colorScheme.error) else Text("Your cost, before markup") },
                modifier = Modifier.weight(1f).testTag("type_item_price")
            )
            OutlinedTextField(
                value = laborText, onValueChange = { laborText = it }, label = { Text("Labor hours") }, singleLine = true, keyboardOptions = numbers,
                supportingText = { Text("For the whole line") },
                modifier = Modifier.weight(1f).testTag("type_item_labor")
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = wasteText, onValueChange = { typedWaste = it }, label = { Text("Waste %") }, singleLine = true, keyboardOptions = numbers,
                modifier = Modifier.weight(1f).testTag("type_item_waste")
            )
            ExposedDropdownMenuBox(expanded = categoryOpen, onExpandedChange = { categoryOpen = it }, modifier = Modifier.weight(1f)) {
                OutlinedTextField(
                    value = category, onValueChange = {}, readOnly = true, label = { Text("Type of work") }, singleLine = true,
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = categoryOpen) },
                    modifier = Modifier.fillMaxWidth().menuAnchor(MenuAnchorType.PrimaryNotEditable).testTag("type_item_category")
                )
                ExposedDropdownMenu(expanded = categoryOpen, onDismissRequest = { categoryOpen = false }) {
                    ConstructionCategories.ALL.forEach { c -> DropdownMenuItem(text = { Text(c) }, onClick = { pickedCategory = c; categoryOpen = false }) }
                }
            }
        }
        OutlinedTextField(
            value = number, onValueChange = { number = it.take(80) }, label = { Text("Item number, if you have it") }, singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("type_item_number")
        )
        if (inBook != null) {
            Text(
                "In your Price Book: ${inBook.itemName}, ${EstimateCalculator.formatCurrency(inBook.unitCost)} per ${inBook.unit}",
                style = MaterialTheme.typography.bodySmall, modifier = Modifier.testTag("type_item_in_book")
            )
            if (inBook.unitCost > 0.0 && (price != inBook.unitCost || !unit.equals(inBook.unit, ignoreCase = true))) TextButton(
                onClick = { priceText = EstimateCalculator.formatDecimal(inBook.unitCost); unit = inBook.unit },
                modifier = Modifier.heightIn(min = 48.dp).testTag("type_item_use_book_price")
            ) { Text("Use this price") }
        } else Row(
            Modifier.fillMaxWidth().clickable { saveToBook = !saveToBook }.heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Save it in the Price Book too", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Switch(checked = saveToBook, onCheckedChange = { saveToBook = it }, modifier = Modifier.testTag("type_item_save"))
        }
        Button(
            onClick = {
                if (qty != null) onAdd(
                    TypedItem(
                        name.trim(), category, qty, unit.trim().ifBlank { "each" }, wasteText.toDoubleOrNull()?.coerceAtLeast(0.0) ?: 0.0,
                        price, labor, number.trim(), saveToBook && inBook == null
                    )
                )
            },
            enabled = name.isNotBlank() && qty != null,
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("type_item_add")
        ) { Text("Put it on the quote", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold) }
    }
}
