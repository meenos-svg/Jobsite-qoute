package com.example.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.EstimateEntity
import com.example.data.GlobalSettings
import com.example.data.JobReceiptEntity
import com.example.data.LaborEntryEntity
import com.example.domain.EstimateCalculator
import com.example.domain.TmInvoice
import com.example.domain.TmInvoiceCalculator
import com.example.domain.TmInvoiceOptions
import java.util.Calendar
import java.util.Locale

private enum class InvoicePeriod(val label: String) { ALL("All time"), LAST_7("Last 7 days"), LAST_14("Last 14 days"), THIS_MONTH("This month") }

private fun periodStart(p: InvoicePeriod, now: Long): Long? = when (p) {
    InvoicePeriod.ALL -> null
    InvoicePeriod.LAST_7, InvoicePeriod.LAST_14 -> Calendar.getInstance().apply {
        timeInMillis = now
        add(Calendar.DAY_OF_YEAR, if (p == InvoicePeriod.LAST_7) -6 else -13)
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis
    InvoicePeriod.THIS_MONTH -> Calendar.getInstance().apply {
        timeInMillis = now
        set(Calendar.DAY_OF_MONTH, 1)
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis
}

private fun numberText(v: Double): String =
    if (v == Math.floor(v)) v.toLong().toString() else String.format(Locale.US, "%.2f", v)

/** Entry card on the Field tab (admins only). */
@Composable
fun TmInvoiceEntryCard(laborHours: Double, receiptCount: Int, onOpen: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(start = 12.dp, end = 4.dp, top = 10.dp, bottom = 10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Time & Materials invoice",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                InfoTip(HelpTopics.TmInvoice)
            }
            Text(
                String.format(Locale.US, "%.2f hrs clocked · %d receipt(s) logged", laborHours, receiptCount),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.size(8.dp))
            OutlinedButton(
                onClick = onOpen,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(end = 8.dp)
                    .heightIn(min = 52.dp)
                    .testTag("field_open_tm_invoice")
            ) {
                Icon(Icons.Default.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Build T&M invoice")
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TmInvoiceSheet(
    estimate: EstimateEntity,
    settings: GlobalSettings,
    laborEntries: List<LaborEntryEntity>,
    receipts: List<JobReceiptEntity>,
    onScanReceipt: () -> Unit,
    onGeneratePdf: (TmInvoice) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var invoiceNumber by rememberSaveable(estimate.id) { mutableStateOf(TmInvoiceCalculator.defaultInvoiceNumber(estimate.id)) }
    var rateText by rememberSaveable(estimate.id) { mutableStateOf(numberText(settings.hourlyLaborRate)) }
    var markupText by rememberSaveable(estimate.id) { mutableStateOf(numberText(settings.materialMarkupPct)) }
    var paidText by rememberSaveable(estimate.id) { mutableStateOf("") }
    var terms by rememberSaveable(estimate.id) { mutableStateOf("Due on receipt") }
    var notes by rememberSaveable(estimate.id) { mutableStateOf("") }
    var roundQuarter by rememberSaveable(estimate.id) { mutableStateOf(true) }
    var addTax by rememberSaveable(estimate.id) { mutableStateOf(false) }
    var periodName by rememberSaveable(estimate.id) { mutableStateOf(InvoicePeriod.ALL.name) }
    val period = InvoicePeriod.entries.firstOrNull { it.name == periodName } ?: InvoicePeriod.ALL

    val now = remember { System.currentTimeMillis() }
    val options = TmInvoiceOptions(
        invoiceNumber = invoiceNumber.trim(),
        periodStartMs = periodStart(period, now),
        laborRatePerHour = rateText.toDoubleOrNull() ?: 0.0,
        materialMarkupPct = markupText.toDoubleOrNull() ?: 0.0,
        roundToQuarterHour = roundQuarter,
        addSalesTax = addTax,
        taxRatePct = settings.taxRatePct,
        taxMaterialsOnly = settings.taxMaterialsOnly,
        paymentsReceived = paidText.toDoubleOrNull() ?: 0.0,
        terms = terms.trim(),
        notes = notes
    )
    val invoice = TmInvoiceCalculator.build(laborEntries, receipts, options)
    val running = laborEntries.count { it.isRunning }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Time & Materials invoice", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                InfoTip(HelpTopics.TmInvoice)
            }
            Text(
                "Bill to: ${estimate.clientName.ifBlank { "(no client name)" }}" +
                    if (estimate.jobAddress.isNotBlank()) " · ${estimate.jobAddress}" else "",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Text("Work period", style = MaterialTheme.typography.labelLarge)
            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                InvoicePeriod.entries.forEach { p ->
                    FilterChip(selected = p == period, onClick = { periodName = p.name }, label = { Text(p.label) })
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = rateText, onValueChange = { rateText = it.filter { c -> c.isDigit() || c == '.' } },
                    label = { Text("Labor rate \$/hr") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = markupText, onValueChange = { markupText = it.filter { c -> c.isDigit() || c == '.' } },
                    label = { Text("Material markup %") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.weight(1f)
                )
            }
            ToggleRow("Round time up to 15 minutes (per person, per day)", roundQuarter) { roundQuarter = it }
            ToggleRow(
                "Add sales tax (${numberText(settings.taxRatePct)}%" + (if (settings.taxMaterialsOnly) " on materials)" else " on total)"),
                addTax
            ) { addTax = it }
            if (addTax) {
                Text(
                    "Receipts usually include the tax you already paid. Only turn this on if you need to charge tax again.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            HorizontalDivider()
            // Labor summary
            Text("Labor", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            if (invoice.laborLines.isEmpty()) {
                Muted("No finished clock entries in this period. Use the time clock above to log hours.")
            } else {
                invoice.laborLines.forEach { l ->
                    LineRow("${l.dateLabel} · ${l.worker} · ${String.format(Locale.US, "%.2f", l.hours)} h", EstimateCalculator.formatCurrency(l.amount))
                }
            }
            if (running > 0) Muted("$running clock(s) still running — stop them to include that time.")

            // Materials summary
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Materials (receipts)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                OutlinedButton(onClick = onScanReceipt, modifier = Modifier.testTag("tm_invoice_scan_receipt")) {
                    Icon(Icons.Default.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Scan receipt")
                }
            }
            Muted("After scanning, tap \"Log as job expense\" and it shows up here.")
            if (invoice.materialLines.isEmpty()) {
                Muted("No receipts logged for this period yet.")
            } else {
                invoice.materialLines.forEach { m ->
                    LineRow("${m.dateLabel} · ${m.vendor}", EstimateCalculator.formatCurrency(m.amount))
                }
            }

            HorizontalDivider()
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = invoiceNumber, onValueChange = { invoiceNumber = it.take(30) },
                    label = { Text("Invoice #") }, singleLine = true, modifier = Modifier.weight(1f)
                )
                OutlinedTextField(
                    value = paidText, onValueChange = { paidText = it.filter { c -> c.isDigit() || c == '.' } },
                    label = { Text("Paid so far \$") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.weight(1f)
                )
            }
            OutlinedTextField(
                value = terms, onValueChange = { terms = it.take(60) },
                label = { Text("Terms") }, singleLine = true, modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = notes, onValueChange = { notes = it.take(1000) },
                label = { Text("Notes on invoice (optional)") }, minLines = 2, modifier = Modifier.fillMaxWidth()
            )

            // Totals
            Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = MaterialTheme.shapes.medium) {
                Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    LineRow(String.format(Locale.US, "Labor (%.2f h)", invoice.laborHours), EstimateCalculator.formatCurrency(invoice.laborTotal))
                    LineRow("Materials (cost ${EstimateCalculator.formatCurrency(invoice.materialCost)})", EstimateCalculator.formatCurrency(invoice.materialTotal))
                    if (invoice.tax.signum() > 0) LineRow("Sales tax", EstimateCalculator.formatCurrency(invoice.tax))
                    if (invoice.paymentsReceived.signum() > 0) LineRow("Paid so far", "−" + EstimateCalculator.formatCurrency(invoice.paymentsReceived))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Balance due", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        Text(EstimateCalculator.formatCurrency(invoice.balanceDue), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    }
                }
            }

            Button(
                onClick = { onGeneratePdf(invoice) },
                enabled = !invoice.isEmpty && invoiceNumber.isNotBlank(),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
                    .testTag("tm_invoice_generate_pdf")
            ) {
                Icon(Icons.Default.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Generate & share PDF")
            }
            Spacer(Modifier.size(12.dp))
        }
    }
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun LineRow(label: String, value: String) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun Muted(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
