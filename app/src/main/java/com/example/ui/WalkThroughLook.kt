package com.example.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.example.domain.DoorPlan
import com.example.domain.DoorRough
import com.example.domain.WalkNumbers
import com.example.domain.WalkSheet

/** Everything to look at in a room. Each tap on Missing, Replace or Remove counts one more. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LookList(r: WalkSheet.Room, sheet: WalkSheet, open: Boolean, onToggle: () -> Unit, onChange: (WalkSheet.Room) -> Unit) {
    val fix = r.look.values.sumOf { it.fix }
    Row(Modifier.fillMaxWidth().clickable(onClick = onToggle).heightIn(min = 48.dp).testTag("walk_look"), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Look at everything", style = MaterialTheme.typography.titleSmall)
            Text(if (r.look.isEmpty()) "Outlets, switches, covers, smoke detectors, what comes out" else "${r.look.size} looked at, $fix to fix", style = MaterialTheme.typography.bodySmall)
        }
        Text(if (open) "Close" else "Open", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
    }
    if (!open) return
    Text("Tap once for each one: 3 taps on Replace is 3 to replace.", style = MaterialTheme.typography.bodySmall)
    sheet.things().forEach { thing ->
        val l = r.look[thing] ?: WalkSheet.Look()
        fun put(n: WalkSheet.Look) = onChange(r.marked(thing, n))
        fun label(word: String, n: Int) = if (n > 0) "$word $n" else word
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(thing, Modifier.weight(1f))
            if (!l.isBlank) IconButton(onClick = { put(WalkSheet.Look()) }, modifier = Modifier.testTag("walk_look_clear_$thing")) { Icon(Icons.Default.Close, contentDescription = "Clear $thing") }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(l.ok, { put(l.copy(ok = !l.ok)) }, label = { Text("OK") }, modifier = Modifier.testTag("walk_ok_$thing"))
            FilterChip(l.missing > 0, { put(l.copy(missing = l.missing + 1)) }, label = { Text(label("Missing", l.missing)) }, modifier = Modifier.testTag("walk_missing_$thing"))
            FilterChip(l.replace > 0, { put(l.copy(replace = l.replace + 1)) }, label = { Text(label("Replace", l.replace)) }, modifier = Modifier.testTag("walk_replace_$thing"))
            FilterChip(l.remove > 0, { put(l.copy(remove = l.remove + 1)) }, label = { Text(label("Remove", l.remove)) }, modifier = Modifier.testTag("walk_remove_$thing"))
        }
    }
    Text("Plaster falling off", style = MaterialTheme.typography.titleSmall)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        WalkBox("Spots", r[WalkSheet.F.PLASTER_SPOTS], Modifier.weight(1f), { WalkNumbers.count(it) }) { onChange(r.with(WalkSheet.F.PLASTER_SPOTS, it)) }
        WalkBox("About how many sq ft", r[WalkSheet.F.PLASTER_SQFT], Modifier.weight(1f), { WalkNumbers.number(it) }) { onChange(r.with(WalkSheet.F.PLASTER_SQFT, it)) }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        WalkSheet.PLASTER.forEach { m ->
            val on = r[WalkSheet.F.PLASTER_WITH] == m
            FilterChip(on, { onChange(r.with(WalkSheet.F.PLASTER_WITH, if (on) "" else m)) }, label = { Text(m) }, modifier = Modifier.testTag("walk_plaster_$m"))
        }
    }
    var name by remember { mutableStateOf("") }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(name, { name = it }, Modifier.weight(1f).testTag("walk_look_name"), label = { Text("Something else to take out", maxLines = 2) }, singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences))
        Button({ val n = name.trim(); val l = r.look[n] ?: WalkSheet.Look(); onChange(r.marked(n, l.copy(remove = l.remove + 1))); name = "" }, enabled = name.isNotBlank(),
            modifier = Modifier.heightIn(min = 48.dp).testTag("walk_look_add")) { Text("Add") }
    }
    HorizontalDivider()
}

/** New doors, each with its own size and swing. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DoorList(doors: List<WalkSheet.Door>, sheet: WalkSheet, onJob: (WalkSheet) -> Unit, onChange: (List<WalkSheet.Door>) -> Unit) {
    doors.forEachIndexed { i, d ->
        fun put(n: WalkSheet.Door) = onChange(doors.toMutableList().also { it[i] = n })
        key(i, doors.size) {
            var tapped by remember { mutableIntStateOf(0) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (doors.size == 1) "Door" else "Door ${i + 1}", Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
                TextButton({ onChange(doors.toMutableList().also { it.add(i + 1, d) }) }, Modifier.testTag("walk_door_again_$i")) { Text("Another like it") }
                IconButton({ onChange(doors.filterIndexed { j, _ -> j != i }) }) { Icon(Icons.Default.Close, contentDescription = "Remove door ${i + 1}") }
            }
            Text("What's there now", style = MaterialTheme.typography.titleMedium)
            Text("Leave blank if there's no door there.", style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                key(tapped) { WalkBox("Width now (in)", d.nowWidth, Modifier.weight(1f), { WalkSheet.Door.inches(it) }) { put(d.copy(nowWidth = it)) } }
                key(tapped) { WalkBox("Height now (in)", d.nowHeight, Modifier.weight(1f), { WalkSheet.Door.inches(it) }) { put(d.copy(nowHeight = it)) } }
            }
            HorizontalDivider()
            Text("New door", style = MaterialTheme.typography.titleMedium)
            if (d.kind.isBlank()) Text("Pick the kind first. Swing and rough opening depend on it.", style = MaterialTheme.typography.bodySmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DoorPlan.Kind.entries.filter { it != DoorPlan.Kind.WINDOW }.forEach { k -> FilterChip(d.kind == k.word, { put(d.copy(kind = if (d.kind == k.word) "" else k.word)) }, label = { Text(k.label) }) }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                key(tapped) { WalkBox("New width (in)", d.width, Modifier.weight(1f), { d.copy(width = it).widthIn() }) { put(d.copy(width = it)) } }
                key(tapped) { WalkBox("New height (in)", d.height, Modifier.weight(1f), { d.copy(height = it).heightIn() }) { put(d.copy(height = it)) } }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("80", "84", "96").forEach { v -> FilterChip(d.heightIn() == v.toInt(), { put(d.copy(height = v)); tapped++ }, label = { Text("$v in tall") }) }
            }
            // The size there now is easy to put in the new door's box
            val low = d.heightIn()
            if (low != null && low < WalkSheet.Door.STOCK_HEIGHT && d.nowHeight.isBlank()) {
                Text("A new door $low in tall is a custom door. Stock is ${WalkSheet.Door.STOCK_HEIGHT}.", style = MaterialTheme.typography.bodySmall)
                TextButton({ put(d.copy(nowHeight = d.height, height = "")); tapped++ }, Modifier.testTag("walk_that_is_now")) { Text("$low is the one there now") }
            }
            var math by remember { mutableStateOf(false) }
            val roughW = sheet.roughWidth(d)
            val roughH = sheet.roughHeight(d)
            if (!d.cut && (roughW != null || roughH != null)) Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Rough opening: " + listOfNotNull(roughW?.let { "${DoorRough.tape(it)} in wide" }, roughH?.let { "${DoorRough.tape(it)} in high" }).joinToString(", "), style = MaterialTheme.typography.bodyMedium)
                    if (roughW != null) Text("${d.widthIn()} door + 1/8 reveal each side + ${DoorRough.tape(sheet.jambOf(d)!!)} jamb each side + ${DoorRough.tape(sheet.rackingOf(d)!!)} for racking", style = MaterialTheme.typography.bodySmall)
                }
                if (d.hinged) TextButton({ math = !math }) { Text(if (math) "Done" else "Change") }
            }
            if (d.hinged && (math || (d.widthIn() != null && roughW == null || d.heightIn() != null && roughH == null))) {
                Text("For the whole job:", style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    WalkBox("Jamb board (3/4)", sheet[WalkSheet.Job.JAMB], Modifier.weight(1f), { DoorRough.parse(it) }) { onJob(sheet.with(WalkSheet.Job.JAMB, it)) }
                    WalkBox("Racking (1/4)", sheet[WalkSheet.Job.RACKING], Modifier.weight(1f), { DoorRough.parse(it) }) { onJob(sheet.with(WalkSheet.Job.RACKING, it)) }
                }
                WalkBox("Taller than the door by (2 1/2)", sheet[WalkSheet.Job.OVER], Modifier.fillMaxWidth(), { DoorRough.parse(it) }) { onJob(sheet.with(WalkSheet.Job.OVER, it)) }
                Text("Just this door:", style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    WalkBox("Jamb, this door", d.jamb, Modifier.weight(1f), { DoorRough.parse(it) }) { put(d.copy(jamb = it)) }
                    WalkBox("Racking, this door", d.racking, Modifier.weight(1f), { DoorRough.parse(it) }) { put(d.copy(racking = it)) }
                }
                WalkBox("Taller by, this door", d.over, Modifier.fillMaxWidth(), { DoorRough.parse(it) }) { put(d.copy(over = it)) }
            }
            val nowH = WalkSheet.Door.inches(d.nowHeight)
            val nowW = WalkSheet.Door.inches(d.nowWidth)
            val short = d.hinged && nowH != null && nowH in 60 until WalkSheet.Door.STOCK_HEIGHT
            if (short || d.gotWider || (d.grows && !d.widen)) {
                Text("Expand the opening for the new door?", style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(d.grows, { put(if (short) d.copy(height = "${WalkSheet.Door.STOCK_HEIGHT}", cut = false) else d); tapped++ }, label = { Text("Yes") }, modifier = Modifier.testTag("walk_expand_yes"))
                    val fits = !d.grows && (d.cut || nowH == null || d.heightIn() == nowH) && (nowW == null || d.widthIn() == nowW)
                    FilterChip(fits, { put(d.copy(height = nowH?.toString() ?: d.height, width = nowW?.toString() ?: d.width, widen = false, cut = false)); tapped++ }, label = { Text("No") }, modifier = Modifier.testTag("walk_expand_no"))
                }
                Text(when {
                    d.grows -> "The opening work goes in the scope" + if (d.kind == DoorPlan.Kind.EXTERIOR.word) ", with cribbing for the sill." else "."
                    d.cut -> "Cut down to $nowH in, on a change order, form filed first. Take the door bottom off, cut, put it back in the cut end and bend the edge back."
                    d.custom -> "Custom door, ${d.heightIn()} in tall, made to fit. It needs a price."
                    else -> "Yes is a stock 80 in door. No is a custom door made to fit."
                }, style = MaterialTheme.typography.bodySmall)
                if (short && (d.cut || d.custom)) TextButton({ put(if (d.cut) d.copy(height = "$nowH", cut = false) else d.copy(height = "${WalkSheet.Door.STOCK_HEIGHT}", cut = true)); tapped++ }, Modifier.testTag("walk_cut")) {
                    Text(if (d.cut) "Back to a custom door" else "Other: cut the door down (custom work)")
                }
                if (d.cut) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    WalkBox("Hours to cut it", d.cutHours, Modifier.weight(1f), { WalkNumbers.number(it) }) { put(d.copy(cutHours = it)) }
                    WalkBox("Price to cut it ($)", d.cutCost, Modifier.weight(1f), { WalkNumbers.number(it) }) { put(d.copy(cutCost = it)) }
                }
            } else FilterChip(d.widen, { put(d.copy(widen = !d.widen)) }, label = { Text("Expand the opening") })
            if (d.grows) {
                Text("What kind of wall?", style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(WalkSheet.Door.FRAMED to "Wood framed", WalkSheet.Door.BRICK to "Brick or masonry").forEach { (v, t) ->
                        FilterChip(d.above == v, { put(d.copy(above = if (d.above == v) "" else v)) }, label = { Text(t) }, modifier = Modifier.testTag("walk_wall_$v"))
                    }
                    FilterChip(d.moveElectrical, { put(d.copy(moveElectrical = !d.moveElectrical)) }, label = { Text("Electrical in the way") })
                }
                val brick = d.above == WalkSheet.Door.BRICK
                if (d.above == WalkSheet.Door.FRAMED) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(WalkSheet.YES to "Load bearing", "no" to "Not load bearing", "unsure" to "Not sure").forEach { (v, t) ->
                            FilterChip(d.loadBearing == v, { put(d.copy(load = if (d.load == v) "" else v, bearing = false)) }, label = { Text(t) }, modifier = Modifier.testTag("walk_load_$v"))
                        }
                    }
                    if (d.loadBearing == WalkSheet.YES) {
                        Text("Room for a 2x6 header?", style = MaterialTheme.typography.titleSmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(WalkSheet.YES to "Yes", "no" to "No").forEach { (v, t) -> FilterChip(d.room == v, { put(d.copy(room = if (d.room == v) "" else v)) }, label = { Text(t) }, modifier = Modifier.testTag("walk_room26_$v")) }
                        }
                    }
                    if (d.headerPick().isNotBlank()) Text("Header: ${d.headerPick()}." + if (d.loadBearing == WalkSheet.YES) " Check the size against code for the load above." else "", style = MaterialTheme.typography.bodySmall)
                }
                if (brick) Text("A brick wall gets a new lintel, not a wood header. Have it sized for the wall.", style = MaterialTheme.typography.bodySmall)
                WalkBox(if (brick) "Lintel: what it is, size and length" else "Different header", d.header, Modifier.fillMaxWidth(), { it }) { put(d.copy(header = it)) }
                if (brick && d.header.isNotBlank() && d.lintelPick().isBlank()) Text("Say what it is too, like steel angle or concrete, with its size and length. Until then it stays on Still needed.", style = MaterialTheme.typography.bodySmall)
                WalkBox(if (brick) "Hours to open up the wall" else "Hours to reframe the opening", d.changeHours, Modifier.fillMaxWidth(), { WalkNumbers.number(it) }) { put(d.copy(changeHours = it)) }
                if (d.moveElectrical) WalkBox("Hours to move the electrical", d.electricalHours, Modifier.fillMaxWidth(), { WalkNumbers.number(it) }) { put(d.copy(electricalHours = it)) }
            } else if (d.heightChanges || d.gotNarrower) WalkBox("Hours to close the opening in", d.changeHours, Modifier.fillMaxWidth(), { WalkNumbers.number(it) }) { put(d.copy(changeHours = it)) }
            if (d.hinged) {
                Text("Stand in the doorway, back against the hinges. Which way does the door swing?", style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SwingPick("left", d.swing == "left", Modifier.weight(1f)) { put(d.copy(swing = if (d.swing == "left") "" else "left")) }
                    SwingPick("right", d.swing == "right", Modifier.weight(1f)) { put(d.copy(swing = if (d.swing == "right") "" else "right")) }
                }
                if (d.kind == DoorPlan.Kind.EXTERIOR.word) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("in" to "Opens into the house", "out" to "Opens outside").forEach { (v, t) -> FilterChip(d.opens == v, { put(d.copy(opens = if (d.opens == v) "" else v)) }, label = { Text(t) }) }
                }
                WalkBox("Wall thickness (in), for the jamb", d.wall, Modifier.fillMaxWidth(), { it }) { put(d.copy(wall = it)) }
            }
        }
    }
    OutlinedButton({ onChange(doors + WalkSheet.Door()) }, Modifier.heightIn(min = 48.dp).testTag("walk_add_door")) { Text("+ Add a door") }
}

/** The door seen from above: the dot is you, back to the hinges, looking across the opening. */
@Composable
private fun SwingPick(side: String, on: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val line = MaterialTheme.colorScheme.onSurface
    val mark = MaterialTheme.colorScheme.primary
    Surface(onClick = onClick, shape = MaterialTheme.shapes.small, modifier = modifier.testTag("walk_swing_$side").semantics { contentDescription = "Swings $side" + if (on) ", picked" else "" },
        border = BorderStroke(if (on) 3.dp else 1.dp, if (on) mark else MaterialTheme.colorScheme.outline)) {
        Column(Modifier.padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Canvas(Modifier.size(120.dp, 100.dp)) {
                val y = size.height / 2
                val hinge = Offset(size.width * 0.22f, y)
                val door = size.width * 0.5f - 6f
                val w = 4.dp.toPx()
                drawLine(line, Offset(0f, y), hinge, w * 2)
                drawLine(line, Offset(hinge.x + door, y), Offset(size.width, y), w * 2)
                // Looking across the opening from the hinges, left is up
                val up = if (side == "left") -1 else 1
                drawLine(mark, hinge, Offset(hinge.x, y + up * door * 0.8f), w)
                drawArc(mark, if (up < 0) 270f else 0f, 90f, false, Offset(hinge.x - door, y - door * 0.8f), Size(door * 2, door * 1.6f), style = Stroke(w / 3))
                drawCircle(line, w * 1.4f, Offset(hinge.x + w * 3.2f, y))
                drawLine(line, Offset(hinge.x + w * 5, y), Offset(hinge.x + w * 9, y), w / 2)
            }
            Text(if (side == "left") "Left hand" else "Right hand")
        }
    }
}
