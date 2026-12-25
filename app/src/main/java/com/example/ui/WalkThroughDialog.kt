package com.example.ui

import android.app.Activity
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.domain.WalkSheet
import com.example.domain.WalkSizes
import java.util.Locale

/**
 * The walk-through: name the room, type or say what's up in it, add pictures. Every change is saved through [onChange]
 * as it's typed. [onAdd] puts it on the quote, with true to go on to the AI Estimate.
 */
@Composable
fun WalkThroughDialog(
    title: String,
    start: WalkSheet,
    onChange: (WalkSheet) -> Unit,
    onAdd: (WalkSheet, Boolean) -> Unit,
    onCopy: (String) -> Unit,
    onNotify: (String) -> Unit,
    onClose: () -> Unit,
    photos: WalkPhotos
) {
    var heard by remember { mutableStateOf<(String) -> Unit>({}) }
    val speech = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.takeIf { it.isNotBlank() }?.let { heard(it) }
    }
    val listen: ((String) -> Unit) -> Unit = { onText ->
        heard = onText
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, Locale.getDefault())
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Say what's up in this room")
        }
        runCatching { speech.launch(intent) }.onFailure { onNotify("Voice typing isn't available on this phone. Type it instead.") }
    }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false, decorFitsSystemWindows = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            WalkThroughContent(title, start, onChange, onAdd, onCopy, onClose, listen, Modifier.systemBarsPadding().imePadding(), photos)
        }
    }
}

@Composable
internal fun WalkThroughContent(
    title: String,
    start: WalkSheet,
    onChange: (WalkSheet) -> Unit,
    onAdd: (WalkSheet, Boolean) -> Unit,
    onCopy: (String) -> Unit,
    onClose: () -> Unit,
    /** Opens the phone's voice typing and hands back what it heard. */
    listen: ((String) -> Unit) -> Unit,
    modifier: Modifier = Modifier,
    photos: WalkPhotos = WalkPhotos()
) {
    var sheet by remember { mutableStateOf(start) }
    var open by remember { mutableStateOf(start.rooms.firstOrNull()?.id) }
    fun set(s: WalkSheet) { sheet = s; onChange(s) }
    // By id, so words land in the right room even if the list changed while he was talking
    fun change(id: String, how: (WalkSheet.Room) -> WalkSheet.Room) {
        val i = sheet.rooms.indexOfFirst { it.id == id }
        if (i >= 0) set(sheet.withRoom(i, how(sheet.rooms[i])))
    }
    fun add(kind: String) { set(sheet.addRoom(kind)); open = sheet.rooms.last().id }
    val camera = rememberRoomCamera(photos) { sheet }
    val ready = !sheet.isBlank || sheet.rooms.any { photos.inRoom(it).isNotEmpty() }

    Column(modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Walk-through", style = MaterialTheme.typography.titleLarge)
                if (title.isNotBlank()) Text(title, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (!sheet.isBlank) TextButton(onClick = { onCopy(sheet.scope()) }) { Text("Copy") }
            IconButton(onClick = onClose, modifier = Modifier.testTag("walk_close")) { Icon(Icons.Default.Close, contentDescription = "Close, keeps what you wrote") }
        }
        HorizontalDivider()
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            sheet.rooms.forEach { r ->
                key(r.id) {
                    RoomCard(r, open == r.id, photos.inRoom(r).size, onToggle = { open = if (open == r.id) null else r.id }, onChange = { n -> change(r.id) { n } },
                        onTalk = { listen { said -> change(r.id) { it.copy(notes = listOf(it.notes.trimEnd(), said.trim()).filter(String::isNotBlank).joinToString("\n")) } } },
                        onRemove = { set(sheet.copy(rooms = sheet.rooms.filterNot { it.id == r.id })); open = null }) { RoomPictures(r, sheet, photos, camera) }
                }
            }
            AddRoom(first = sheet.rooms.isEmpty(), onAdd = ::add)
        }
        HorizontalDivider()
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { onAdd(sheet, true) }, enabled = ready, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("walk_to_estimate")) { Text("Put on the quote, then AI Estimate") }
            OutlinedButton(onClick = { onAdd(sheet, false) }, enabled = ready, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("walk_add_to_quote")) { Text("Just put on the quote") }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AddRoom(first: Boolean, onAdd: (String) -> Unit) {
    var name by remember { mutableStateOf("") }
    fun add() { if (name.isNotBlank()) { onAdd(name); name = "" } }
    Text(if (first) "What room are you in?" else "Next room", style = MaterialTheme.typography.titleMedium)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(name, { name = it }, Modifier.weight(1f).testTag("walk_room_name"), label = { Text("Type the room") }, singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { add() }))
        Button(::add, Modifier.heightIn(min = 48.dp).testTag("walk_room_add"), enabled = name.isNotBlank()) { Text("Add") }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        WalkSheet.ROOM_KINDS.forEach { k -> FilterChip(false, { onAdd(k) }, label = { Text("+ $k") }, modifier = Modifier.testTag("walk_add_$k")) }
    }
}

@Composable
private fun RoomCard(r: WalkSheet.Room, open: Boolean, pictures: Int, onToggle: () -> Unit, onChange: (WalkSheet.Room) -> Unit, onTalk: () -> Unit, onRemove: () -> Unit, pictureStrip: @Composable () -> Unit) {
    var sure by remember { mutableStateOf(false) }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth().clickable(onClick = onToggle).heightIn(min = 48.dp).testTag("walk_open_${r.name}"), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(r.name.ifBlank { "Room" }, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    if (!open) {
                        Text(r.notes.trim().ifBlank { "Nothing yet" }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        if (pictures > 0) Text(if (pictures == 1) "1 picture" else "$pictures pictures", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Text(if (open) "Close" else "Open", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
            }
            if (!open) return@Column
            OutlinedTextField(r.name, { onChange(r.copy(name = it)) }, Modifier.fillMaxWidth().testTag("walk_name"), label = { Text("Room") }, singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences))
            OutlinedTextField(r.notes, { onChange(r.copy(notes = it)) }, Modifier.fillMaxWidth().testTag("walk_notes"), label = { Text("What's up in here?") }, minLines = 5,
                supportingText = WalkSizes.heard(r.name, r.notes).takeIf { it.isNotBlank() }?.let { said -> { Text(said, Modifier.testTag("walk_heard")) } },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences))
            OutlinedButton(onTalk, Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("walk_talk")) { Icon(Icons.Default.Mic, contentDescription = null); Text(" Talk instead of typing") }
            pictureStrip()
            TextButton(onClick = { if (sure || (r.notes.isBlank() && pictures == 0)) onRemove() else sure = true }, modifier = Modifier.testTag("walk_remove")) {
                Text(if (sure) "Tap again to remove ${r.name}" else "Remove room", color = MaterialTheme.colorScheme.error)
            }
        }
    }
}
