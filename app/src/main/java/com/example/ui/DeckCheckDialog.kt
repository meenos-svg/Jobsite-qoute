package com.example.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.domain.DeckCheckResult
import com.example.domain.EstimateCalculator

/**
 * The rules-based deck check (no AI): fixes it can apply, and warnings only the contractor can fix.
 * Apply adds and changes lines; nothing is deleted.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun DeckCheckDialog(
    result: DeckCheckResult,
    onApply: () -> Unit,
    onClose: () -> Unit,
    onEditPlan: () -> Unit = {},
    onEditDoors: () -> Unit = {},
    onEditRooms: () -> Unit = {},
    onEditSiding: () -> Unit = {},
    onEditRoof: () -> Unit = {},
    onEditFloor: () -> Unit = {},
    onEditFrame: () -> Unit = {},
    onEditConcrete: () -> Unit = {},
    onEditEgress: () -> Unit = {},
    onBlueprint: (() -> Unit)? = null,
    onEditRules: (() -> Unit)? = null,
    onCheckAs: ((com.example.domain.CheckKind) -> Unit)? = null,
    showMoney: Boolean = false,
    onSetCrewCost: (Double) -> Unit = {},
    onUseHours: ((com.example.data.EstimateLineItemEntity, Double) -> Unit)? = null,
    onAddDump: ((com.example.domain.QuoteLaborCheck.Dump, Double, Double) -> Unit)? = null,
    onSetRate: ((Double, Double) -> Unit)? = null,
    onOkayHours: ((com.example.data.EstimateLineItemEntity) -> Unit)? = null,
    onTypeHours: ((com.example.data.EstimateLineItemEntity, Double) -> Unit)? = null,
    onSetCushion: ((Double, Boolean) -> Unit)? = null,
    onAskAi: (() -> Unit)? = null,
    rooms: RoomActions? = null,
    fit: FitActions? = null,
    supplies: SupplyActions? = null,
    gaps: GapActions? = null
) {
    val trade = result.kind.title.removeSuffix(" check").lowercase(java.util.Locale.US)
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(if (result.labor != null) "Check quote" else result.kind.title) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                result.labor?.let { FitCheckPart(it.fit, fit) }
                val here = result.kind == com.example.domain.CheckKind.EGRESS
                result.labor?.egress?.let { EgressGapPart(it, onCheckAs?.takeIf { !here }?.let { go -> { go(com.example.domain.CheckKind.EGRESS) } }, fit?.onKeep) }
                result.labor?.let {
                    GapsPart(it, gaps)
                    SuppliesPart(it, supplies)
                    LaborCheckSection(it, showMoney, onSetCrewCost, onUseHours, onAddDump, onSetRate, onOkayHours, onTypeHours, onSetCushion, onAskAi, rooms)
                    androidx.compose.material3.HorizontalDivider()
                }
                if (onCheckAs != null) {
                    Text("Check as", style = MaterialTheme.typography.labelMedium)
                    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (k in com.example.domain.CheckKind.entries) androidx.compose.material3.FilterChip(
                            selected = k == result.kind, onClick = { if (k != result.kind) onCheckAs(k) },
                            label = {
                                val asks = if (rooms == null) 0 else result.labor?.questions?.count { it.trade == k } ?: 0
                                Text(k.title.removeSuffix(" check") + if (asks > 0) " ($asks to answer)" else "")
                            })
                    }
                }
                // The labor above is for the whole job; from here down it is only this trade
                if (result.labor != null) Text(result.kind.title, style = MaterialTheme.typography.titleMedium)
                if (rooms != null) result.labor?.let { labor -> RoomQuestions(labor, labor.questions.filter { it.trade == result.kind }, rooms) }
                if (!result.hasFixes) {
                    Text("Nothing for the app to fix.", style = MaterialTheme.typography.bodyMedium)
                }
                if (result.kind == com.example.domain.CheckKind.FRAME) {
                    Text("Walls to frame", style = MaterialTheme.typography.titleSmall)
                    Text(result.framePlan?.let { (if (it.fromQuote) "Read from the quote: " else "Saved: ") + it.summary() }
                        ?: "None yet: the quote gives no wall lengths.", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = onEditFrame) { Text(if (result.framePlan == null) "Type in the walls" else "Change the walls") }
                } else if (result.kind == com.example.domain.CheckKind.CONCRETE) {
                    Text("Pours", style = MaterialTheme.typography.titleSmall)
                    Text(result.concretePlan?.let { (if (it.fromQuote) "Read from the quote: " else "Saved: ") + it.summary() }
                        ?: "None yet: the quote gives no slab sizes or footings.", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = onEditConcrete) { Text(if (result.concretePlan == null) "Type in the pours" else "Change the pours") }
                } else if (result.kind == com.example.domain.CheckKind.EGRESS) {
                    Text("Egress window", style = MaterialTheme.typography.titleSmall)
                    Text(result.egressPlan?.let { (if (it.guessed.isNotEmpty()) "Partly a guess: " else if (it.fromQuote) "Read from the quote: " else "Saved: ") + it.summary() }
                        ?: "None on this quote.", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = onEditEgress, modifier = Modifier.testTag("edit_egress")) { Text(if (result.egressPlan == null) "Type in the egress window" else "Change the egress window") }
                } else if (result.kind == com.example.domain.CheckKind.ROOF) {

                    Text("Roof", style = MaterialTheme.typography.titleSmall)
                    Text(result.roofPlan?.let { (if (it.fromQuote) "Read from the quote: " else "Saved: ") + it.summary() }
                        ?: "None yet: the quote gives no footprint or squares.", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = onEditRoof) { Text(if (result.roofPlan == null) "Type in the roof" else "Change the roof") }
                } else if (result.kind == com.example.domain.CheckKind.FLOOR) {
                    Text("Floors", style = MaterialTheme.typography.titleSmall)
                    Text(result.floorPlan?.let { (if (it.fromQuote) "Read from the quote: " else "Saved: ") + it.summary() }
                        ?: "None yet: the quote gives no room sizes or floor area.", style = MaterialTheme.typography.bodySmall)
                    TextButton(onClick = onEditFloor) { Text(if (result.floorPlan == null) "Type in the floors" else "Change the floors") }
                } else if (result.kind == com.example.domain.CheckKind.SIDING) {

                    Text("Walls", style = MaterialTheme.typography.titleSmall)
                    Text(
                        result.sidingPlan?.let { (if (it.fromQuote) "Read from the quote: " else "Saved: ") + it.summary() }
                            ?: "None yet: the quote gives no wall sizes or area.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    TextButton(onClick = onEditSiding) { Text(if (result.sidingPlan == null) "Type in the walls" else "Change the walls") }
                } else if (result.kind == com.example.domain.CheckKind.ROOMS) {

                    Text("Rooms", style = MaterialTheme.typography.titleSmall)
                    Text(
                        result.roomPlan?.let { (if (it.fromQuote) "Read from the quote: " else "Saved: ") + it.summary() }
                            ?: "None yet: the quote gives no room sizes.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    TextButton(onClick = onEditRooms) { Text(if (result.roomPlan == null) "Type in the rooms" else "Change the rooms") }
                } else if (result.isDoorCheck) {
                    Text("Openings", style = MaterialTheme.typography.titleSmall)
                    Text(
                        result.doorPlan?.let { (if (it.fromQuote) "Read from the quote: " else "Saved: ") + it.summary() }
                            ?: "None yet: the quote names no door sizes.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    TextButton(onClick = onEditDoors) { Text(if (result.doorPlan == null) "Type in the openings" else "Change the openings") }
                } else {
                    Text("Deck plan", style = MaterialTheme.typography.titleSmall)
                    Text(
                        result.plan?.let { (if (it.fromQuote) "Read from the quote: " else "Saved: ") + it.summary() }
                            ?: "None yet. The check only fixes known mistakes until it has one.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    TextButton(onClick = onEditPlan) { Text(if (result.plan == null) "Type in the deck plan" else "Change the deck plan") }
                    if (onEditRules != null) TextButton(onClick = onEditRules) { Text("Deck rules") }
                    if (result.plan != null && onBlueprint != null) {
                        Text("Want a blueprint? It draws this plan as a full set: overall plan, rail plan, framing and side view for each level, stairs and a material list.",
                            style = MaterialTheme.typography.bodySmall)
                        TextButton(onClick = onBlueprint) { Text("Build a blueprint") }
                    }
                }
                result.factsNote?.let {
                    Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (result.additions.isNotEmpty()) {
                    Text("Add (${result.additions.size})", style = MaterialTheme.typography.titleSmall)
                    result.additions.forEach { a ->
                        Text(
                            "+ ${a.itemName} — ${fmtQty(a.qty)} ${a.unit}" +
                                (if (a.unitMaterialCost > 0.0) " @ ${EstimateCalculator.formatCurrency(a.unitMaterialCost)}" else "") +
                                (if (a.laborHours > 0.0) ", ${EstimateCalculator.formatDecimal(a.laborHours)} man-hours"
                                    else if (com.example.domain.NeedsHours.takesTime(a.category, a.unit, a.itemName)) ", no man-hours yet" else ""),
                            style = MaterialTheme.typography.bodySmall
                        )
                        if (a.verificationNote.isNotBlank()) {
                            Text(
                                a.verificationNote,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                if (result.updates.isNotEmpty()) {
                    Text("Change (${result.updates.size})", style = MaterialTheme.typography.titleSmall)
                    result.updates.forEach { u ->
                        val line = if (u.newItemName != null && u.newItemName != u.itemName) {
                            "• ${u.itemName}\n   → ${u.newItemName}" +
                                (if (u.newQty != u.oldQty) " (qty ${fmtQty(u.oldQty)} → ${fmtQty(u.newQty)})" else "")
                        } else if (u.newQty == u.oldQty && u.newLaborHours != u.oldLaborHours) {
                            "• ${u.itemName}: ${fmtQty(u.oldLaborHours)} → ${fmtQty(u.newLaborHours)} man-hours"
                        } else {
                            "• ${u.itemName}: ${fmtQty(u.oldQty)} → ${fmtQty(u.newQty)} ${u.unit}"
                        }
                        Text(line, style = MaterialTheme.typography.bodySmall)
                        if (u.reason.isNotBlank()) {
                            Text(
                                u.reason,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                if (result.warnings.isNotEmpty()) {
                    Text("Fix these yourself", style = MaterialTheme.typography.titleSmall)
                    result.warnings.forEach { w ->
                        Text("• $w", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                }
                Text(
                    "Checked by the app's own rules, not AI." +
                        (if (result.hasFixes) " \"Apply $trade fixes\" only adds and changes the lines listed under ${result.kind.title}; nothing is deleted." +
                            (if (result.labor != null) " Labor, missing parts, dump fees, blades and bags have their own buttons at the top." else "") + " Redo the scope afterward." else ""),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            if (result.hasFixes) TextButton(onClick = onApply) { Text("Apply $trade fixes") }
        },
        dismissButton = {
            TextButton(onClick = onClose) { Text(if (result.hasFixes) "Not now" else "Close") }
        }
    )
}

private fun fmtQty(v: Double): String =
    if (v % 1.0 == 0.0) v.toInt().toString() else String.format(java.util.Locale.US, "%.2f", v).trimEnd('0').trimEnd('.')
