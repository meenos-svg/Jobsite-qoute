package com.example.ui

import android.app.Activity
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.EstimateLineItemEntity
import com.example.data.PriceBookIdNormalizer
import com.example.domain.CalculatedLineItem
import com.example.domain.EstimateCalculator
import com.example.domain.JobChangeOrdersSummary
import com.example.domain.LowesFirstLookup
import com.example.domain.OldPrices
import com.example.domain.RoomWords
import com.example.ui.theme.MonoNumberLarge
import com.example.ui.theme.MonoNumberSmall
import java.math.BigDecimal
import java.util.Locale

/** One row in the Add menu or behind the three dots. */
data class QuoteMenuItem(val label: String, val icon: ImageVector, val tag: String, val enabled: Boolean = true, val onClick: () -> Unit)

/** The things behind the three dots that open on their own page. */
internal enum class QuoteTool(val title: String) {
    STATUS("Status"),
    RATES("Rates, markups and tax"),
    AI("Go over the quote with AI"),
    PHOTOS("Photos and receipts"),
    START("Start or finish this job"),
    HELP("What do these fields mean?"),
    CLOSE_OUT("Close out the job")
}

@Composable
internal fun QuoteMenu(open: Boolean, items: List<QuoteMenuItem>, onDismiss: () -> Unit) {
    DropdownMenu(expanded = open, onDismissRequest = onDismiss) {
        items.forEach { item ->
            DropdownMenuItem(
                text = { Text(item.label, style = MaterialTheme.typography.bodyLarge) },
                leadingIcon = { Icon(item.icon, contentDescription = null) },
                enabled = item.enabled,
                onClick = { onDismiss(); item.onClick() },
                modifier = Modifier.testTag(item.tag)
            )
        }
    }
}

/** A whole page for one thing from the three dots, with a close button at the top. */
@Composable
internal fun QuoteToolPage(title: String, onClose: () -> Unit, content: @Composable () -> Unit) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.systemBarsPadding().imePadding()) {
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                    IconButton(onClick = onClose, modifier = Modifier.testTag("quote_tool_close")) { Icon(Icons.Default.Close, contentDescription = "Close") }
                }
                HorizontalDivider()
                Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) { content() }
            }
        }
    }
}

/** Opens the phone's voice typing with [prompt] on it and hands back what it heard. */
@Composable
internal fun rememberVoiceTyping(prompt: String, onNotify: (String) -> Unit): ((String) -> Unit) -> Unit {
    var heard by remember { mutableStateOf<(String) -> Unit>({}) }
    val speech = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.takeIf { it.isNotBlank() }?.let { heard(it) }
    }
    return { onText ->
        heard = onText
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
            putExtra(RecognizerIntent.EXTRA_PROMPT, prompt)
        }
        runCatching { speech.launch(intent) }.onFailure { onNotify("Voice typing isn't available on this phone. Type it instead.") }
    }
}

/** The one box at the top of the quote: say the room and what it needs, and it goes on. */
@Composable
internal fun RoomBox(
    quoteId: Long,
    rooms: List<String>,
    busy: Boolean,
    listen: ((String) -> Unit) -> Unit,
    onPutOn: (String) -> Unit,
    onOpenRooms: () -> Unit,
    modifier: Modifier = Modifier
) {
    var text by rememberSaveable(quoteId) { mutableStateOf("") }
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shape = MaterialTheme.shapes.large,
        modifier = modifier.fillMaxWidth().testTag("room_box")
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("What room, and what does it need?", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                placeholder = { Text("Bathroom, 8 by 10. New tub, tile the floor, move the door…") },
                minLines = 2,
                maxLines = 8,
                supportingText = if (text.isBlank()) null else {
                    {
                        val room = RoomWords.split(text).first
                        Text(
                            when {
                                rooms.any { it.trim().equals(room, ignoreCase = true) } -> "Adds to $room, already on this quote."
                                room == RoomWords.NO_ROOM -> "Start with the room to keep rooms apart."
                                else -> "Goes under $room."
                            },
                            Modifier.testTag("room_box_goes_in")
                        )
                    }
                },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier.fillMaxWidth().testTag("room_box_text")
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                FilledTonalButton(
                    onClick = { listen { said -> text = listOf(text.trimEnd(), said.trim()).filter(String::isNotBlank).joinToString(" ") } },
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.weight(1f).heightIn(min = 52.dp).testTag("room_box_talk")
                ) {
                    Icon(Icons.Default.Mic, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Talk", style = MaterialTheme.typography.titleSmall)
                }
                Button(
                    onClick = { onPutOn(text.trim()); text = "" },
                    enabled = text.isNotBlank() && !busy,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.weight(1f).heightIn(min = 52.dp).testTag("room_box_put_on")
                ) { Text("Put it on", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold) }
            }
            if (rooms.isNotEmpty()) TextButton(onClick = onOpenRooms, contentPadding = PaddingValues(0.dp), modifier = Modifier.heightIn(min = 48.dp).testTag("room_box_rooms")) {
                Text("Rooms so far: ${rooms.joinToString(", ")}", maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            }
        }
    }
}

/** "On this quote (24)" with the Add menu beside it. */
@Composable
internal fun OnThisQuoteHeader(count: Int, note: String, noteIsWarning: Boolean, addItems: List<QuoteMenuItem>) {
    var open by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("On this quote ($count)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            if (note.isNotBlank()) Text(
                note, style = MaterialTheme.typography.bodySmall,
                color = if (noteIsWarning) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("quote_list_note")
            )
        }
        if (addItems.isNotEmpty()) Box {
            OutlinedButton(onClick = { open = true }, shape = MaterialTheme.shapes.medium, modifier = Modifier.heightIn(min = 48.dp).testTag("quote_add_button")) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(4.dp))
                Text("Add", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            }
            QuoteMenu(open, addItems) { open = false }
        }
    }
}

/** What the list needs from him, in one line: "2 have no price, 1 may be a duplicate". */
internal fun quoteListNote(noPrice: Int, duplicates: Int): String = listOfNotNull(
    if (noPrice > 0) "$noPrice ${if (noPrice == 1) "has" else "have"} no price" else null,
    if (duplicates > 0) "$duplicates may be ${if (duplicates == 1) "a duplicate" else "duplicates"}" else null
).joinToString(", ")

/** The quote's lines by category, in the order each category first shows up. */
internal fun linesByCategory(lines: List<CalculatedLineItem>): List<Pair<String, List<CalculatedLineItem>>> =
    lines.groupBy { it.item.category.trim().ifBlank { "General" } }.toList()

@Composable
internal fun CategoryRow(name: String, lines: List<CalculatedLineItem>) {
    Row(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        Text(name, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        Text(
            EstimateCalculator.formatCurrency(lines.fold(BigDecimal.ZERO) { sum, l -> sum + l.lineTotal }),
            style = MonoNumberSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.testTag("category_total_$name")
        )
    }
}

/** Total and margin, with Check and Send. The margin has its own line so it's never cut off. */
@Composable
internal fun QuoteTotalBar(
    total: BigDecimal,
    changeOrders: JobChangeOrdersSummary,
    margin: (@Composable () -> Unit)?,
    onCheck: (() -> Unit)?,
    onSend: () -> Unit
) {
    Surface(color = MaterialTheme.colorScheme.surfaceContainerHigh, tonalElevation = 4.dp, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f)) {
                    val revised = changeOrders.hasApprovedChangeOrders
                    Text(
                        if (revised) "Total with ${changeOrders.approvedCount} change order${if (changeOrders.approvedCount == 1) "" else "s"}" else "Total",
                        style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    val shown = EstimateCalculator.formatCurrency(if (revised) changeOrders.revisedContractTotal else total)
                    // A big total shrinks to fit beside the buttons instead of being cut off
                    var shrink by remember(shown) { mutableFloatStateOf(1f) }
                    Text(
                        shown, style = MonoNumberLarge, fontSize = MonoNumberLarge.fontSize * shrink, color = MaterialTheme.colorScheme.primary,
                        maxLines = 1, softWrap = false, onTextLayout = { if (it.hasVisualOverflow && shrink > 0.5f) shrink *= 0.92f },
                        modifier = Modifier.testTag("quote_total")
                    )
                    if (revised) Text(
                        "First bid ${EstimateCalculator.formatCurrency(changeOrders.originalBidTotal)}",
                        style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (onCheck != null) OutlinedButton(
                    onClick = onCheck, shape = MaterialTheme.shapes.medium, contentPadding = PaddingValues(horizontal = 14.dp),
                    modifier = Modifier.heightIn(min = 48.dp).testTag("quote_deck_check_button")
                ) { Text("Check", style = MaterialTheme.typography.titleSmall, maxLines = 1) }
                Button(
                    onClick = onSend, shape = MaterialTheme.shapes.medium, contentPadding = PaddingValues(horizontal = 14.dp),
                    modifier = Modifier.heightIn(min = 48.dp).testTag("view_proposal_quick_button")
                ) {
                    Text("Send", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, maxLines = 1)
                    Spacer(Modifier.width(4.dp))
                    Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null, modifier = Modifier.size(18.dp))
                }
            }
            margin?.invoke()
        }
    }
}

/** One tappable line that opens something, used for things that need a look before he goes on. */
@Composable
internal fun NoticeRow(text: String, tag: String, onClick: () -> Unit) {
    Surface(onClick = onClick, color = MaterialTheme.colorScheme.primaryContainer, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth().testTag(tag)) {
        Row(Modifier.padding(horizontal = 12.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.weight(1f))
            Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null, tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(16.dp))
        }
    }
}

/** A plain row that opens its own details under it, for the Scope tab. */
@Composable
internal fun FoldRow(icon: ImageVector, title: String, summary: String, tag: String, startOpen: Boolean = false, key: Any? = null, openWhen: Any? = null, content: @Composable () -> Unit) {
    var open by rememberSaveable(key) { mutableStateOf(startOpen) }
    LaunchedEffect(openWhen) { if (openWhen != null) open = true }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            Modifier.fillMaxWidth().clickable { open = !open }.heightIn(min = 56.dp).testTag(tag),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(24.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(rowArrow(open), contentDescription = if (open) "Close $title" else "Open $title", tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (open) content()
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    }
}

/** The grey line under an item: how much, how long, and where its number or price came from. */
internal fun lineFacts(line: CalculatedLineItem, noNumber: String?, photos: Int, googlePriceDate: Long?): String {
    val item = line.item
    val number = PriceBookIdNormalizer.normalize(item.matchedSkuCode)
    return listOfNotNull(
        "${line.billedQty} ${item.unit}",
        if (item.laborHours > 0.0) "${EstimateCalculator.formatDecimal(item.laborHours)} ${if (item.laborHours == 1.0) "hour" else "hours"}" else null,
        if (LowesFirstLookup.isLowesItemNumber(number)) "Item $number" else noNumber,
        googlePriceDate?.let { "Google price ${shortDate(it)}" },
        if (photos > 0) "$photos ${if (photos == 1) "photo" else "photos"}" else null
    ).joinToString(", ")
}

/** The orange line under an item: only what he has to look at. */
internal fun lineNeeds(item: EstimateLineItemEntity, duplicate: Boolean, oldPriceDate: Long?, priceNotFromLowes: String?, checkNumber: Boolean = false): List<String> = listOfNotNull(
    when {
        OldPrices.missing(item) != null -> "No price"
        com.example.domain.UnitPrice.wholePieceOn(item) != null -> "Looks like a whole ${com.example.domain.UnitPrice.wholePieceOn(item)}'s price"
        oldPriceDate != null -> "Old price, ${shortDate(oldPriceDate)}"
        priceNotFromLowes != null -> "Not Lowe's price"
        else -> null
    },
    if (checkNumber) "Check this item number" else null,
    if (duplicate) "May be a duplicate" else null,
    if (item.needsVerification) "Check on site" + item.verificationNote.trim().trimEnd('.').let { if (it.isBlank()) "" else ": $it" } else null
)
