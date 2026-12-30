package com.example.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.EstimateLineItemEntity
import com.example.domain.EstimateCalculation

/** Each item with a switch. One that's off still counts in the price, but the client only sees its type of work. */
@Composable
internal fun ProposalHiddenItems(calculation: EstimateCalculation, totalOnly: Boolean, onToggle: (EstimateLineItemEntity) -> Unit, onHideAll: (Boolean) -> Unit) {
    Text(
        "Turn an item off and the client won't see it by name. It stays in the price, under its type of work." +
            if (totalOnly) " Totals only already hides every item, so this matters when you pick Every item." else "",
        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(
            onClick = { onHideAll(false) }, enabled = calculation.hiddenLineCount > 0, shape = MaterialTheme.shapes.medium,
            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("proposal_show_all_items_button")
        ) { Text("Show all") }
        OutlinedButton(
            onClick = { onHideAll(true) }, enabled = calculation.visibleLineCount > 0, shape = MaterialTheme.shapes.medium,
            modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("proposal_hide_all_items_button")
        ) { Text("Hide all") }
    }
    Column {
        calculation.lines.forEach { line ->
            Row(
                Modifier.fillMaxWidth().clickable { onToggle(line.item) }.heightIn(min = 56.dp).testTag("proposal_visibility_row_${line.item.id}"),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column(Modifier.weight(1f)) {
                    Text(line.item.itemName, style = MaterialTheme.typography.bodyLarge)
                    Text("${line.item.category}, ${line.billedQty} ${line.item.unit}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(checked = !line.item.hiddenInClientProposal, onCheckedChange = { onToggle(line.item) }, modifier = Modifier.testTag("proposal_visibility_toggle_${line.item.id}"))
            }
        }
    }
}
