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
import androidx.compose.foundation.layout.RowScope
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
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.ProjectPhotoEntity
import com.example.domain.DeckPlan
import com.example.domain.DoorPlan
import com.example.domain.FloorPlan
import com.example.domain.WalkNumbers
import com.example.domain.WalkResult
import com.example.domain.WalkSheet
import com.example.domain.WalkSheet.F
import com.example.domain.WalkSheet.Job
import com.example.domain.WalkSheet.Task
import com.example.domain.WalkTalk
import java.util.Locale

/**
 * The walk-through: a card per room, tick the work, fill the boxes, add your own boxes and rooms. Every change is saved
 * through [onChange] as it's typed. Review shows the written scope and counts before anything goes on the quote.
 */
@Composable
fun WalkThroughDialog(
    title: String,
    start: WalkSheet,
    onChange: (WalkSheet) -> Unit,
    review: suspend (WalkSheet) -> WalkResult,
    onAdd: (WalkSheet, Boolean) -> Unit,
    onCopy: (String) -> Unit,
    onNotify: (String) -> Unit,
    onClose: () -> Unit,
    photos: WalkPhotos,
    ownWork: OwnWork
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
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Say the room, sizes and what's getting done")
        }
        runCatching { speech.launch(intent) }.onFailure { onNotify("Voice typing isn't available on this phone. Type it instead.") }
    }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false, decorFitsSystemWindows = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            WalkThroughContent(title, start, onChange, review, onAdd, onCopy, onClose, listen, Modifier.systemBarsPadding().imePadding(), photos, ownWork)
        }
    }
}

@Composable
internal fun WalkThroughContent(
    title: String,
    start: WalkSheet,
    onChange: (WalkSheet) -> Unit,
    review: suspend (WalkSheet) -> WalkResult,
    onAdd: (WalkSheet, Boolean) -> Unit,
    onCopy: (String) -> Unit,
    onClose: () -> Unit,
    /** Opens the phone's voice typing and hands back what it heard. */
    listen: ((String) -> Unit) -> Unit,
    modifier: Modifier = Modifier,
    photos: WalkPhotos = WalkPhotos(),
    ownWork: OwnWork = OwnWork()
) {
    var sheet by remember { mutableStateOf(start) }
    var open by remember { mutableIntStateOf(if (start.rooms.isEmpty()) -1 else 0) }
    var reviewing by remember { mutableStateOf(false) }
    // Open in one room, open in the next: he works down the same list
    var looking by remember { mutableStateOf(false) }
    var talked by remember { mutableStateOf<Talked?>(null) }
    // Boxes keep their own text while you type; a new number here makes them read the sheet again
    var reload by remember { mutableIntStateOf(0) }
    fun set(s: WalkSheet) { sheet = s; onChange(s) }
    val camera = rememberRoomCamera(photos) { sheet }
    fun heard(text: String) {
        val said = WalkTalk.fill(sheet, open, text)
        val doorAsks = said.sheet.rooms.mapNotNull { it.foldDoors().second }
        val r = said.copy(sheet = said.sheet.withDoors(), asks = said.asks + doorAsks)
        val at = r.sheet.rooms.getOrNull(r.room)?.name.orEmpty()
        talked = Talked(sheet, if (r.filled.isEmpty()) "No box matched. What you said is in the notes for $at." else r.filled.joinToString("\n"), r.asks)
        set(r.sheet); open = r.room; reload++
    }

    Column(modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(if (reviewing) "Check it over" else "Walk-through", style = MaterialTheme.typography.titleLarge)
                if (title.isNotBlank()) Text(title, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
            }
            IconButton(onClick = onClose, modifier = Modifier.testTag("walk_close")) { Icon(Icons.Default.Close, contentDescription = "Close, keeps what you wrote") }
        }
        HorizontalDivider()
        if (reviewing) {
            WalkReview(sheet, review, Modifier.weight(1f), onBack = { reviewing = false }, onAdd = { onAdd(sheet, it) }, onCopy = onCopy)
        } else {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                sheet.rooms.forEachIndexed { i, r ->
                    // keyed by place and count, so removing a room doesn't leave its half-typed text in the next one
                    androidx.compose.runtime.key(i, sheet.rooms.size, reload) {
                        RoomCard(r, open == i, onToggle = { open = if (open == i) -1 else i }, onChange = { set(sheet.withRoom(i, it)) },
                            onRemove = { set(sheet.copy(rooms = sheet.rooms.filterIndexed { j, _ -> j != i })); open = -1 },
                            pictures = photos.inRoom(r), ownWork = ownWork, sheet = sheet, onJob = ::set, look = { LookList(r, sheet, looking, { looking = !looking }) { set(sheet.withRoom(i, it)) } }) { RoomPictures(r, sheet, photos, camera) }
                    }
                }
                AddRoom(first = sheet.rooms.isEmpty()) { kind -> set(sheet.addRoom(kind)); open = sheet.rooms.lastIndex }
                if (sheet.rooms.isNotEmpty()) androidx.compose.runtime.key(reload) { JobCard(sheet, ::set) }
            }
            HorizontalDivider()
            talked?.let { t ->
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).heightIn(max = 180.dp).verticalScroll(rememberScrollState()).testTag("walk_filled")) {
                        t.asks.forEach { Text(it, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.error) }
                        Text(t.filled, style = MaterialTheme.typography.bodySmall)
                    }
                    TextButton(onClick = { set(t.before); if (open !in t.before.rooms.indices) open = t.before.rooms.lastIndex; reload++; talked = null }) { Text("Undo") }
                    TextButton(onClick = { talked = null }) { Text("OK") }
                }
            }
            Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = { listen(::heard) }, modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("walk_talk")) {
                    Icon(Icons.Default.Mic, contentDescription = null); Text(" Talk")
                }
                Button(onClick = { reviewing = true }, enabled = !sheet.isBlank, modifier = Modifier.heightIn(min = 48.dp).testTag("walk_review")) { Text("Scope and materials") }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AddRoom(first: Boolean, onAdd: (String) -> Unit) {
    Text(if (first) "Where are you starting?" else "Add a room", style = MaterialTheme.typography.titleMedium)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        WalkSheet.ROOM_KINDS.forEach { k -> FilterChip(false, { onAdd(k) }, label = { Text("+ $k") }, modifier = Modifier.testTag("walk_add_$k")) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RoomCard(r: WalkSheet.Room, open: Boolean, onToggle: () -> Unit, onChange: (WalkSheet.Room) -> Unit, onRemove: () -> Unit,
    pictures: List<ProjectPhotoEntity>, ownWork: OwnWork, sheet: WalkSheet, onJob: (WalkSheet) -> Unit, look: @Composable () -> Unit, pictureStrip: @Composable () -> Unit) {
    var sure by remember { mutableStateOf(false) }
    @Composable fun RowScope.box(f: F, read: (String) -> Any?) = WalkBox(f.label, r[f], Modifier.weight(1f), read) { onChange(r.with(f, it)) }
    @Composable fun chip(f: F) = FilterChip(r.on(f), { onChange(r.toggle(f)) }, label = { Text(f.label) })
    @Composable fun pick(f: F, options: List<Pair<String, String>>) = options.forEach { (value, label) ->
        FilterChip(r[f] == value, { onChange(r.with(f, if (r[f] == value) "" else value)) }, label = { Text(label) })
    }
    fun words(t: String): Any = t
    val feet = { t: String -> WalkNumbers.feet(t) }
    val count = { t: String -> WalkNumbers.count(t) }
    val number = { t: String -> WalkNumbers.number(t) }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth().clickable(onClick = onToggle).heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(r.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    if (!open) Text(listOfNotNull(r[F.SIZE].ifBlank { null }, (r.tasks.map { it.label } + r.own.filter { it.on }.map { it.name }).joinToString(", ").ifBlank { null },
                        r.look.values.sumOf { it.fix }.takeIf { it > 0 }?.let { "$it to fix" },
                        if (pictures.isEmpty()) null else if (pictures.size == 1) "1 picture" else "${pictures.size} pictures").joinToString(" • ").ifBlank { "Nothing yet" },
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(if (open) "Close" else "Open", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
            }
            if (!open) return@Column
            WalkBox("Name", r.name, Modifier.fillMaxWidth(), ::words) { onChange(r.copy(name = it)) }
            pictureStrip()
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { box(F.SIZE) { WalkNumbers.size(it) }; box(F.HEIGHT, feet) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { box(F.DOORS, count); box(F.WINDOWS, count) }
            look()

            Text("What's getting done", style = MaterialTheme.typography.titleSmall)
            Task.entries.forEach { t ->
                val on = t in r.tasks
                Row(Modifier.fillMaxWidth().clickable { onChange(r.copy(tasks = if (on) r.tasks - t else r.tasks + t)) }.testTag("walk_task_${t.name}"), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(on, null, Modifier.padding(12.dp)); Text(t.label)
                }
                if (on) Column(Modifier.padding(start = 12.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    when (t) {
                        Task.TEAR_OUT -> { Row { box(F.TEAR_WHAT, ::words) }; Row { box(F.TEAR_HOURS, number) } }
                        Task.FRAMING -> {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { box(F.WALL_FT, feet); box(F.WALL_OPENINGS, count) }
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { pick(F.STUD, listOf("2x4" to "2x4", "2x6" to "2x6")); chip(F.OUTSIDE); chip(F.BEARING) }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { box(F.FIX_STUDS, count); box(F.FIX_HOURS, number) }
                        }
                        Task.DRYWALL -> {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { chip(F.DW_WALLS); chip(F.DW_CEILING); chip(F.DW_NEW_WALL) }
                            Row { box(F.DW_PATCH, number) }
                            val whole = r.on(F.DW_WALLS) || r.on(F.DW_CEILING)
                            if (whole && (WalkNumbers.number(r[F.DW_PATCH]) ?: 0.0) > 0) {
                                Text("Counting new board on the whole ${listOfNotNull("walls".takeIf { r.on(F.DW_WALLS) }, "ceiling".takeIf { r.on(F.DW_CEILING) }).joinToString(" and ")}, plus the patches.", style = MaterialTheme.typography.bodySmall)
                                TextButton({ onChange(r.with(F.DW_WALLS, "").with(F.DW_CEILING, "")) }, Modifier.testTag("walk_only_patches")) { Text("It's only patches") }
                            }
                            Row { box(F.DW_HOURS, number) }
                        }
                        Task.PAINT -> {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { chip(F.PT_WALLS); chip(F.PT_CEILING); chip(F.PT_TRIM) }
                            Row { box(F.PT_HOURS, number) }
                        }
                        Task.OPENINGS -> {
                            DoorList(r.doors, sheet, onJob) { onChange(r.copy(doors = it)) }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { box(F.NEW_WINDOWS, count); box(F.WINDOW_SIZE) { WalkNumbers.inches(it) } }
                            Row { box(F.HANG_HOURS, number) }
                        }
                        Task.FLOOR -> {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { pick(F.FLOOR_KIND, FloorPlan.Type.entries.map { it.word to it.label }); chip(F.FLOOR_BASE) }
                            Row { box(F.FLOOR_HOURS, number) }
                        }
                    }
                }
            }
            OwnWorkList(r, ownWork, onChange)
            ExtraBoxes(r.extras) { onChange(r.copy(extras = it)) }
            OutlinedTextField(r.notes, { onChange(r.copy(notes = it)) }, label = { Text("Notes (just for you)") }, minLines = 2, modifier = Modifier.fillMaxWidth().testTag("walk_notes"),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences))
            TextButton(onClick = { if (sure || r.isBlank) onRemove() else sure = true }) {
                Text(if (sure) "Tap again to remove ${r.name}" else "Remove room", color = MaterialTheme.colorScheme.error)
            }
        }
    }
}

/** Kinds of work he named himself, to use again in any room or job. */
class OwnWork(val kinds: List<WalkSheet.OwnKind> = emptyList(), val remember: (String) -> Unit = {}, val forget: (String) -> Unit = {})

/** His own work, ticked and filled in like the built-in kinds, with ones he made before a tap away. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OwnWorkList(r: WalkSheet.Room, work: OwnWork, onChange: (WalkSheet.Room) -> Unit) {
    fun number(t: String): Any? = WalkNumbers.number(t)
    r.own.forEachIndexed { i, o ->
        fun put(n: WalkSheet.Own) = onChange(r.copy(own = r.own.toMutableList().also { it[i] = n }))
        androidx.compose.runtime.key(i, r.own.size) {
            Row(Modifier.fillMaxWidth().clickable { put(o.copy(on = !o.on)) }.testTag("walk_own_${o.name}"), verticalAlignment = Alignment.CenterVertically) {
                Checkbox(o.on, null, Modifier.padding(12.dp)); Text(o.name, Modifier.weight(1f))
                IconButton(onClick = { onChange(r.copy(own = r.own.filterIndexed { j, _ -> j != i })) }) { Icon(Icons.Default.Close, contentDescription = "Take ${o.name} out of this room") }
            }
            if (o.on) Column(Modifier.padding(start = 12.dp, bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    WalkSheet.Own.UNITS.forEach { u -> FilterChip(o.unit == u, { put(o.copy(unit = u)) }, label = { Text(u) }) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    WalkBox("How much", o.qty, Modifier.weight(1f), { o.copy(qty = it).count() }) { put(o.copy(qty = it)) }
                    WalkBox("Labor hours", o.hours, Modifier.weight(1f), ::number) { put(o.copy(hours = it)) }
                }
                WalkBox("Material $ per ${o.unit} (0 if labor only)", o.cost, Modifier.fillMaxWidth(), ::number) { put(o.copy(cost = it)) }
                WalkBox("Details for the scope", o.details, Modifier.fillMaxWidth(), { it }) { put(o.copy(details = it)) }
            }
        }
    }
    var name by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf(false) }
    fun add() {
        val clean = name.trim()
        if (clean.isBlank()) return
        onChange(r.withOwn(work.kinds.firstOrNull { it.name.equals(clean, ignoreCase = true) } ?: WalkSheet.OwnKind(clean)))
        work.remember(clean); name = ""
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(name, { name = it }, Modifier.weight(1f).testTag("walk_own_name"), label = { Text("Not on the list? Name it", maxLines = 2) }, singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { add() }))
        Button(onClick = ::add, enabled = name.isNotBlank(), modifier = Modifier.heightIn(min = 48.dp).testTag("walk_own_add")) { Text("Add") }
    }
    val before = work.kinds.filter { k -> editing || r.own.none { it.name.equals(k.name, ignoreCase = true) } }
    if (before.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        before.forEach { k ->
            FilterChip(false, { if (editing) work.forget(k.name) else onChange(r.withOwn(k)) }, label = { Text(if (editing) "Forget ${k.name}" else "+ ${k.name}") }, modifier = Modifier.testTag("walk_kind_${k.name}"))
        }
        TextButton(onClick = { editing = !editing }) { Text(if (editing) "Done" else "Edit") }
    } else if (editing) editing = false
}

/** Boxes added by hand: a name and what to write in it. */
@Composable
private fun ExtraBoxes(extras: List<WalkSheet.Extra>, onChange: (List<WalkSheet.Extra>) -> Unit) {
    extras.forEachIndexed { i, e ->
        androidx.compose.runtime.key(i, extras.size) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                WalkBox("Box name", e.label, Modifier.weight(0.4f), { it }) { v -> onChange(extras.toMutableList().also { it[i] = e.copy(label = v) }) }
                WalkBox(e.label.ifBlank { "What goes here" }, e.value, Modifier.weight(0.6f), { it }) { v -> onChange(extras.toMutableList().also { it[i] = e.copy(value = v) }) }
                IconButton(onClick = { onChange(extras.filterIndexed { j, _ -> j != i }) }) { Icon(Icons.Default.Close, contentDescription = "Remove ${e.label.ifBlank { "box" }}") }
            }
        }
    }
    OutlinedButton(onClick = { onChange(extras + WalkSheet.Extra("")) }, modifier = Modifier.heightIn(min = 48.dp).testTag("walk_add_box")) { Text("+ Add a note box (no price)") }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun JobCard(sheet: WalkSheet, onChange: (WalkSheet) -> Unit) {
    @Composable fun pick(j: Job, options: List<Pair<String, String>>, usual: String = "") = options.forEach { (value, label) ->
        FilterChip(sheet[j].ifBlank { usual } == value, { onChange(sheet.with(j, if (sheet[j] == value) "" else value)) }, label = { Text(label) })
    }
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Whole job", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { pick(Job.OLD_HOUSE, listOf(WalkSheet.YES to Job.OLD_HOUSE.label)); pick(Job.HAUL, listOf("Dumpster" to "Dumpster", "Haul" to "Haul it off")) }
            if (sheet[Job.HAUL].isNotBlank()) WalkBox(Job.HAUL_COST.label, sheet[Job.HAUL_COST], Modifier.fillMaxWidth(), { WalkNumbers.number(it) }) { onChange(sheet.with(Job.HAUL_COST, it)) }
            if (sheet.rooms.any { Task.FRAMING in it.tasks }) {
                Text("Stud spacing", style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { pick(Job.SPACING, listOf("12" to "12 in", "16" to "16 in", "24" to "24 in"), usual = "16") }
            }
            if (sheet.rooms.any { Task.PAINT in it.tasks }) {
                Text("Coats of paint", style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { pick(Job.COATS, listOf("1" to "1", "2" to "2", "3" to "3"), usual = "2") }
            }
            val seen = sheet.lookLines()
            if (seen.isNotEmpty()) {
                Text("Things you marked, each", style = MaterialTheme.typography.titleSmall)
                seen.forEach { (name, count) ->
                    val rate = sheet.rates[name] ?: WalkSheet.Rate()
                    fun put(v: WalkSheet.Rate) = onChange(sheet.copy(rates = sheet.rates + (name to v)))
                    androidx.compose.runtime.key(name) {
                        Text("$name ($count)", style = MaterialTheme.typography.bodyMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (!name.startsWith("Remove ")) WalkBox("$ each", rate.cost, Modifier.weight(1f), { WalkNumbers.number(it) }) { put(rate.copy(cost = it)) }
                            WalkBox("Minutes each", rate.minutes, Modifier.weight(1f), { WalkNumbers.number(it) }) { put(rate.copy(minutes = it)) }
                        }
                    }
                }
            }
            ExtraBoxes(sheet.extras) { onChange(sheet.copy(extras = it)) }
        }
    }
}

/** What the last talk filled in, and the sheet from before it for Undo. */
private class Talked(val before: WalkSheet, val filled: String, val asks: List<String>)

/** One box. [read] returns null when what's typed can't be used; the box says so and keeps the text. */
@Composable
internal fun WalkBox(label: String, value: String, modifier: Modifier, read: (String) -> Any?, onChange: (String) -> Unit) {
    var text by remember { mutableStateOf(value) }
    val bad = text.isNotBlank() && read(text) == null
    OutlinedTextField(
        value = text, onValueChange = { text = it; onChange(it) }, label = { Text(label, maxLines = 2) }, isError = bad, singleLine = true,
        supportingText = if (bad) { { Text("Can't read this") } } else null,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text), modifier = modifier.testTag("walk_box_$label")
    )
}

@Composable
private fun WalkReview(sheet: WalkSheet, review: suspend (WalkSheet) -> WalkResult, modifier: Modifier, onBack: () -> Unit, onAdd: (estimate: Boolean) -> Unit, onCopy: (String) -> Unit) {
    var result by remember { mutableStateOf<WalkResult?>(null) }
    LaunchedEffect(sheet) { result = review(sheet) }
    val r = result
    Column(modifier.fillMaxWidth()) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (r == null) { CircularProgressIndicator(); return@Column }
            @Composable fun head(t: String, warn: Boolean = false) = Text(t, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
                color = if (warn) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface, modifier = Modifier.padding(top = 8.dp))
            @Composable fun item(t: String) = Text("• $t", style = MaterialTheme.typography.bodyMedium)
            if (r.needed.isNotEmpty()) { head("Still needed (${r.needed.size})", warn = true); Text("Left out of the counts until you fill these in.", style = MaterialTheme.typography.bodySmall); r.needed.forEach { item(it) } }
            if (r.unpriced.isNotEmpty()) { head("No price yet (${r.unpriced.size})", warn = true); Text("These go on the quote at \$0 until you price them.", style = MaterialTheme.typography.bodySmall); r.unpriced.forEach { item(it.itemName) } }
            head("Scope of work")
            Text(r.scope.ifBlank { "Nothing to write yet." })
            if (r.scope.isNotBlank()) TextButton(onClick = { onCopy(r.scope) }) { Text("Copy the scope") }
            if (r.additions.isNotEmpty()) {
                head("Goes on the quote (${r.additions.size})")
                r.additions.forEach { a ->
                    item(if (a.itemName.startsWith("Labor: ")) a.itemName + ": " + (if (a.laborHours > 0) "${DeckPlan.n(a.laborHours)} hours" else "hours not filled in") else "${DeckPlan.n(a.qty)} ${a.unit} ${a.itemName}")
                }
                Text("${DeckPlan.n(r.additions.sumOf { it.laborHours })} labor hours in all. Prices are typical retail until you check them.", style = MaterialTheme.typography.bodySmall)
            }
            if (r.updates.isNotEmpty()) {
                head("Changes on the quote (${r.updates.size})")
                r.updates.forEach { u ->
                    item(u.itemName + if (u.newItemName != null) " is now ${u.newItemName}" else if (u.newQty != u.oldQty) ": ${DeckPlan.n(u.oldQty)} to ${DeckPlan.n(u.newQty)}" else if (u.newLaborHours == u.oldLaborHours) ": price filled in" else ": ${DeckPlan.n(u.oldLaborHours)} to ${DeckPlan.n(u.newLaborHours)} hours")
                }
            }
            if (r.headsUp.isNotEmpty()) { head("Look at these"); r.headsUp.forEach { item(it) } }
        }
        HorizontalDivider()
        val ready = r != null && (r.hasLines || r.scope.isNotBlank())
        Button(onClick = { onAdd(true) }, enabled = ready, modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 12.dp).heightIn(min = 48.dp).testTag("walk_to_estimate")) { Text("Put on the quote, then AI Estimate") }
        Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onBack, modifier = Modifier.weight(1f).heightIn(min = 48.dp)) { Text("Back to boxes") }
            OutlinedButton(onClick = { onAdd(false) }, enabled = ready, modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("walk_add_to_quote")) { Text("Put on the quote") }
        }
    }
}
