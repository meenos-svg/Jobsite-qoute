package com.example.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.InvoiceEntity
import com.example.domain.EstimateCalculator
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private fun plainNumber(v: Double): String =
    if (v <= 0.0) "" else if (v == Math.floor(v)) v.toLong().toString() else String.format(Locale.US, "%.2f", v)

/** Invoice tab: is this job billed Time & Materials, and what does a crew hour cost the company. */
@Composable
fun JobBillingCard(
    isTimeAndMaterials: Boolean,
    crewCostPerHour: Double,
    onSetTimeAndMaterials: (Boolean) -> Unit,
    onSetCrewCost: (Double) -> Unit
) {
    var costText by rememberSaveable { mutableStateOf(plainNumber(crewCostPerHour)) }
    LaunchedEffect(crewCostPerHour) {
        if ((costText.toDoubleOrNull() ?: 0.0) != crewCostPerHour) costText = plainNumber(crewCostPerHour)
    }
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Time & Materials job", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                    Text(
                        if (isTimeAndMaterials) "P&L uses what you invoice, receipts, and clocked hours."
                        else "Off: P&L uses the quoted price for this job.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                InfoTip(HelpTopics.TmBilling)
                Switch(checked = isTimeAndMaterials, onCheckedChange = onSetTimeAndMaterials)
            }
            OutlinedTextField(
                value = costText,
                onValueChange = { raw -> costText = raw.filter { it.isDigit() || it == '.' }.take(8) },
                trailingIcon = {
                    val parsed = if (costText.isBlank()) 0.0 else costText.toDoubleOrNull()
                    if (parsed != null && parsed != crewCostPerHour) {
                        TextButton(onClick = { onSetCrewCost(parsed) }) { Text("Save") }
                    }
                },
                label = { Text("Your crew cost \$/hr (wages + burden)") },
                supportingText = { Text("What one worker costs you for an hour, not what you bill. Used for the labor check and T&M profit. Same for all jobs.") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

/** Invoice tab: every saved invoice for this job with paid / balance and payment actions. */
@Composable
fun InvoiceHistoryCard(
    invoices: List<InvoiceEntity>,
    onRecordPayment: (InvoiceEntity, Double) -> Unit,
    onMarkPaid: (InvoiceEntity) -> Unit,
    onMarkUnpaid: (InvoiceEntity) -> Unit,
    onDelete: (InvoiceEntity) -> Unit
) {
    var paymentFor by remember { mutableStateOf<InvoiceEntity?>(null) }
    var deleteFor by remember { mutableStateOf<InvoiceEntity?>(null) }
    val dateFmt = remember { SimpleDateFormat("MMM d, yyyy", Locale.US) }
    val invoiced = invoices.sumOf { it.total }
    val collected = invoices.sumOf { minOf(it.amountPaid, it.total) }

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Saved invoices", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            if (invoices.isEmpty()) {
                Text(
                    "None yet. Tap \"Save & share PDF\" above and the invoice is saved here and counted on the P&L.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                return@Column
            }
            Text(
                "Invoiced ${EstimateCalculator.formatCurrency(invoiced)} · Collected ${EstimateCalculator.formatCurrency(collected)} · " +
                    "Owed ${EstimateCalculator.formatCurrency((invoiced - collected).coerceAtLeast(0.0))}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            invoices.sortedByDescending { it.issuedAt }.forEachIndexed { idx, inv ->
                if (idx > 0) HorizontalDivider()
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("${inv.invoiceNumber} · ${dateFmt.format(Date(inv.issuedAt))}", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                        Text(
                            "Total ${EstimateCalculator.formatCurrency(inv.total)}" +
                                if (inv.isPaid) "" else " · Paid ${EstimateCalculator.formatCurrency(inv.amountPaid)} · Owed ${EstimateCalculator.formatCurrency(inv.balanceDue)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    AssistChip(
                        onClick = { if (inv.isPaid) onMarkUnpaid(inv) else onMarkPaid(inv) },
                        label = { Text(if (inv.isPaid) "Paid" else "Mark paid") }
                    )
                    var menu by remember(inv.id) { mutableStateOf(false) }
                    Box {
                        IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, contentDescription = "Invoice options") }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            if (!inv.isPaid) {
                                DropdownMenuItem(text = { Text("Record a payment") }, onClick = { menu = false; paymentFor = inv })
                            }
                            DropdownMenuItem(text = { Text("Delete invoice") }, onClick = { menu = false; deleteFor = inv })
                        }
                    }
                }
            }
        }
    }

    paymentFor?.let { inv ->
        var amountText by remember(inv.id) { mutableStateOf(plainNumber(inv.balanceDue)) }
        AlertDialog(
            onDismissRequest = { paymentFor = null },
            title = { Text("Payment on ${inv.invoiceNumber}") },
            text = {
                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = it.filter { c -> c.isDigit() || c == '.' }.take(10) },
                    label = { Text("Amount received \$") },
                    supportingText = { Text("Owed: ${EstimateCalculator.formatCurrency(inv.balanceDue)}") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        amountText.toDoubleOrNull()?.takeIf { it > 0.0 }?.let { onRecordPayment(inv, it) }
                        paymentFor = null
                    }
                ) { Text("Save payment") }
            },
            dismissButton = { TextButton(onClick = { paymentFor = null }) { Text("Cancel") } }
        )
    }

    deleteFor?.let { inv ->
        AlertDialog(
            onDismissRequest = { deleteFor = null },
            title = { Text("Delete ${inv.invoiceNumber}?") },
            text = { Text("It will be removed from this job and from the P&L. The PDF you already sent isn't affected.") },
            confirmButton = { TextButton(onClick = { onDelete(inv); deleteFor = null }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { deleteFor = null }) { Text("Cancel") } }
        )
    }
}
