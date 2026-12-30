package com.example.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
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
import com.example.domain.BidGuard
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

/** Invoice tab: Time & Materials invoice built from clocked hours + logged job receipts (admins only). */
@Composable
fun TmInvoicePanel(
    estimate: EstimateEntity,
    settings: GlobalSettings,
    laborEntries: List<LaborEntryEntity>,
    receipts: List<JobReceiptEntity>,
    /** Set when an invoice asks for more than the bid and approved change orders. */
    overBid: (TmInvoice) -> BidGuard.OverBid? = { null },
    onGeneratePdf: (TmInvoice) -> Unit
) {
    var invoiceNumber by rememberSaveable(estimate.id) { mutableStateOf(TmInvoiceCalculator.defaultInvoiceNumber(estimate.id)) }
    var rateText by rememberSaveable(estimate.id) { mutableStateOf(numberText(settings.hourlyLaborRate)) }
    var plumbingText by rememberSaveable(estimate.id) { mutableStateOf(settings.plumbingLaborRate?.let(::numberText).orEmpty()) }
    val hasPlumbing = laborEntries.any { com.example.domain.PlumbingRate.isPlumbingPunch(it.note) }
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
        plumbingRatePerHour = plumbingText.toDoubleOrNull(),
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

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Bill for hours and receipts", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                InfoTip(HelpTopics.TmInvoice)
            }
            Muted(
                "To ${estimate.clientName.ifBlank { "(no client name)" }}" +
                    if (estimate.jobAddress.isNotBlank()) ", ${estimate.jobAddress}" else ""
            )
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

            if (invoice.isEmpty) {
                Text(
                    if (period == InvoicePeriod.ALL) "Nothing to bill yet. Hours clocked on Field and receipts added below show up here."
                    else "No finished hours or receipts in this time.",
                    style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("tm_invoice_empty")
                )
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    LineRow(String.format(Locale.US, "Labor, %.2f hours", invoice.laborHours), EstimateCalculator.formatCurrency(invoice.laborTotal))
                    LineRow("Materials", EstimateCalculator.formatCurrency(invoice.materialTotal))
                    if (invoice.tax.signum() > 0) LineRow("Sales tax", EstimateCalculator.formatCurrency(invoice.tax))
                    if (invoice.paymentsReceived.signum() > 0) LineRow("Paid so far", "−" + EstimateCalculator.formatCurrency(invoice.paymentsReceived))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Balance due", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        Text(
                            EstimateCalculator.formatCurrency(invoice.balanceDue), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold,
                            modifier = Modifier.testTag("tm_invoice_balance")
                        )
                    }
                }
            }
            if (running > 0) Muted(if (running == 1) "1 person is still on the clock. Their time shows up once they clock out." else "$running people are still on the clock. Their time shows up once they clock out.")

            overBid(invoice)?.takeIf { !invoice.isEmpty }?.let { OverBidWarning(it) }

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
                Text("Save & share PDF", fontWeight = FontWeight.Bold)
            }
            if (invoiceNumber.isBlank()) Muted("It needs an invoice number. Open Rate, tax and notes to put one in.")

            if (!invoice.isEmpty) FoldRow(
                Icons.AutoMirrored.Filled.ReceiptLong, "What's on it",
                listOfNotNull(
                    invoice.laborLines.size.takeIf { it > 0 }?.let { "$it ${if (it == 1) "day" else "days"} of labor" },
                    invoice.materialLines.size.takeIf { it > 0 }?.let { "$it ${if (it == 1) "receipt" else "receipts"}" }
                ).joinToString(", "),
                "tm_invoice_lines", key = estimate.id
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    invoice.laborLines.forEach { l ->
                        LineRow("${l.dateLabel} · ${l.worker} · ${String.format(Locale.US, "%.2f", l.hours)} h", EstimateCalculator.formatCurrency(l.amount))
                    }
                    invoice.materialLines.forEach { m ->
                        LineRow("${m.dateLabel} · ${m.vendor}", EstimateCalculator.formatCurrency(m.amount))
                    }
                    if (invoice.materialLines.isNotEmpty()) Muted("Materials cost you ${EstimateCalculator.formatCurrency(invoice.materialCost)} before markup. The client doesn't see that.")
                }
            }

            FoldRow(
                Icons.Default.Tune, "Rate, tax and notes",
                "\$${rateText.ifBlank { "0" }} an hour, ${if (hasPlumbing && plumbingText.isNotBlank()) "\$$plumbingText for plumbing, " else ""}${markupText.ifBlank { "0" }}% on materials, ${if (addTax) "tax added" else "no tax"}",
                "tm_invoice_options", key = estimate.id
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        MoneyField(rateText, "Labor rate \$/hr", Modifier.weight(1f)) { rateText = it }
                        MoneyField(markupText, "Material markup %", Modifier.weight(1f)) { markupText = it }
                    }
                    // Only when someone clocked plumbing, so other invoices don't get another box
                    if (hasPlumbing) MoneyField(plumbingText, "Plumbing rate \$/hr", Modifier.fillMaxWidth()) { plumbingText = it }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = invoiceNumber, onValueChange = { invoiceNumber = it.take(30) },
                            label = { Text("Invoice #") }, singleLine = true, modifier = Modifier.weight(1f)
                        )
                        MoneyField(paidText, "Paid so far \$", Modifier.weight(1f)) { paidText = it }
                    }
                    ToggleRow("Round time up to 15 minutes (per person, per day)", roundQuarter) { roundQuarter = it }
                    ToggleRow(
                        "Add sales tax (${numberText(settings.taxRatePct)}%" + (if (settings.taxMaterialsOnly) " on materials)" else " on total)"),
                        addTax
                    ) { addTax = it }
                    if (addTax) Muted("Receipts usually include the tax you already paid. Only turn this on if you need to charge tax again.")
                    OutlinedTextField(
                        value = terms, onValueChange = { terms = it.take(60) },
                        label = { Text("Terms") }, singleLine = true, modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = notes, onValueChange = { notes = it.take(1000) },
                        label = { Text("Notes on invoice (optional)") }, minLines = 2, modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}

@Composable
private fun MoneyField(value: String, label: String, modifier: Modifier, onChange: (String) -> Unit) = OutlinedTextField(
    value = value, onValueChange = { onChange(it.filter { c -> c.isDigit() || c == '.' }) },
    label = { Text(label) }, singleLine = true,
    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = modifier
)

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
