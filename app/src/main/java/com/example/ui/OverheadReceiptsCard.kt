package com.example.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.domain.EstimateCalculator
import com.example.domain.OverheadReceipt
import com.example.domain.ProfitLossCalculator
import com.example.ui.theme.MonoNumberMedium
import com.example.ui.theme.MonoNumberSmall
import java.math.BigDecimal

private const val SHOWN = 5

/** Admin only: purchases that aren't for a job, this month's total against the monthly overhead figure. */
@Composable
internal fun OverheadReceiptsCard(
    receipts: List<OverheadReceipt>,
    monthlyOverhead: Double,
    onAdd: (vendor: String, date: String, amount: Double, notes: String) -> Unit,
    onDelete: (String) -> Unit,
    thisMonth: String = ProfitLossCalculator.currentYearMonthKey()
) {
    var adding by remember { mutableStateOf(false) }
    var showAll by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf<OverheadReceipt?>(null) }
    val spent = receipts.filter { it.yearMonth == thisMonth }.fold(BigDecimal.ZERO) { a, r -> a.add(r.amount) }

    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth().testTag("overhead_receipts_card")
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Overhead Receipts", style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold))
            Text(
                "Things you bought for the business, not for a job. They don't come off any job's materials.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                EstimateCalculator.formatCurrency(spent) + " this month" +
                    if (monthlyOverhead > 0.0) " of ${EstimateCalculator.formatCurrency(monthlyOverhead)} overhead" else "",
                style = MonoNumberMedium.copy(fontWeight = FontWeight.Bold),
                color = if (monthlyOverhead > 0.0 && spent > BigDecimal.valueOf(monthlyOverhead)) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurface
                },
                modifier = Modifier.testTag("overhead_receipts_month_total")
            )
            (if (showAll) receipts else receipts.take(SHOWN)).forEach { r ->
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.weight(1f)) {
                        Text(r.vendor, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            listOf(r.date, r.notes.replace("\n", ", ")).filter { it.isNotBlank() }.joinToString(" • "),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(EstimateCalculator.formatCurrency(r.amount), style = MonoNumberSmall.copy(fontWeight = FontWeight.Bold))
                    IconButton(onClick = { deleting = r }) {
                        Icon(
                            Icons.Default.DeleteOutline,
                            contentDescription = "Delete overhead receipt from ${r.vendor}",
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { adding = true }, modifier = Modifier.testTag("overhead_receipt_add")) { Text("Add Overhead Receipt") }
                if (receipts.size > SHOWN) {
                    TextButton(onClick = { showAll = !showAll }) { Text(if (showAll) "Show less" else "Show all ${receipts.size}") }
                }
            }
        }
    }

    if (adding) {
        AddManualJobReceiptDialog(
            title = "Add Overhead Receipt",
            intro = "For tools, blades, truck stuff and anything else that isn't for one job.",
            onDismiss = { adding = false },
            onSave = { vendor, date, total, notes ->
                onAdd(vendor, date, total, notes)
                adding = false
            }
        )
    }
    deleting?.let { r ->
        DeleteConfirmationDialog(
            entityLabel = "Overhead Receipt",
            itemName = "${r.vendor} (${EstimateCalculator.formatCurrency(r.amount)})",
            onConfirm = {
                onDelete(r.id)
                deleting = null
            },
            onDismiss = { deleting = null }
        )
    }
}
