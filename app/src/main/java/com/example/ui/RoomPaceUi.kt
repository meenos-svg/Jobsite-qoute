package com.example.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.data.EstimateLineItemEntity
import com.example.domain.EstimateCalculator
import com.example.domain.QuoteLaborCheck
import com.example.domain.RoomPace

/** What the room parts of the labor check can do. */
class RoomActions(
    val onPick: (EstimateLineItemEntity, RoomPace.Pick) -> Unit,
    val onAddTearOut: (Double) -> Unit,
    val onNumbers: (RoomPace.Numbers) -> Unit
)

internal fun roomActions(viewModel: JobSiteViewModel, estimateId: Long) = RoomActions(
    onPick = { line, pick -> viewModel.pickRoom(line, pick) },
    onAddTearOut = { viewModel.addTearOut(estimateId, it) },
    onNumbers = { viewModel.setRoomNumbers(estimateId, it) }
)

/** A few taps, only for what the quote doesn't say. Leaving them alone changes nothing. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RoomQuestions(check: QuoteLaborCheck.Result, questions: List<RoomPace.Question>, rooms: RoomActions) {
    if (questions.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.testTag("room_questions")) {
        Text(if (questions.size == 1) "Quick question" else "Quick questions", style = MaterialTheme.typography.titleSmall)
        questions.forEach { q ->
            key(q.ask, q.line.id) {
                @Composable
                fun answer(label: String, tag: String, pick: RoomPace.Pick) =
                    OutlinedButton(onClick = { rooms.onPick(q.line, pick) }, modifier = Modifier.testTag("${tag}_${q.line.id}")) { Text(label) }
                when (q.ask) {
                    RoomPace.Ask.ROOM -> {
                        Text("${q.line.itemName}: what kind of room?", style = MaterialTheme.typography.bodyMedium)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            answer("Open, like a bedroom", "ask_open", RoomPace.Pick(kind = RoomPace.Kind.OPEN))
                            answer("Tight, like a bathroom", "ask_tight", RoomPace.Pick(kind = RoomPace.Kind.TIGHT))
                            answer("Some of both", "ask_mixed", RoomPace.Pick(kind = RoomPace.Kind.MIXED))
                        }
                    }
                    RoomPace.Ask.COATS -> {
                        Text("${q.line.itemName}: is it going on new drywall?", style = MaterialTheme.typography.bodyMedium)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            answer("New drywall, 3 coats", "ask_three", RoomPace.Pick(coats = 3))
                            answer("Painted before, 2 coats", "ask_two", RoomPace.Pick(coats = 2))
                        }
                    }
                    RoomPace.Ask.TEAR_OUT -> TearOutQuestion(check, q.line, rooms) { answer("No", "ask_no_tear_out", RoomPace.Pick(tearOutAnswered = true)); answer("Already in the hours", "ask_in_hours", RoomPace.Pick(tearOutAnswered = true)) }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TearOutQuestion(check: QuoteLaborCheck.Result, floor: EstimateLineItemEntity, rooms: RoomActions, others: @Composable () -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    Text("Is there an old floor to tear out? There's no demo line on this quote.", style = MaterialTheme.typography.bodyMedium)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        OutlinedButton(onClick = { open = true }, modifier = Modifier.testTag("ask_tear_out_${floor.id}")) { Text("Yes, add it") }
        others()
    }
    if (!open) return
    var text by rememberSaveable { mutableStateOf("") }
    val hours = text.toDoubleOrNull()?.takeIf { it > 0.0 }
    NumberField("Man-hours to tear it out", text, "tear_out_hours") { text = it }
    if (hours != null) {
        TextButton(onClick = { rooms.onAddTearOut(hours) }, modifier = Modifier.testTag("add_tear_out")) { Text("Add tear-out line") }
        Note("${totalChange(check, check.totalWithTearOut(hours))} Next it asks for the dump's charge and hauling.")
    }
}

/** "Bathroom, tight room • 3 coats", and a tap to change it. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RoomOfLine(line: EstimateLineItemEntity, spot: RoomPace.Spot, rooms: RoomActions?) {
    val kind = when (spot.kind) {
        RoomPace.Kind.TIGHT -> listOfNotNull(spot.room, "tight room").joinToString(", ")
        RoomPace.Kind.OPEN -> listOfNotNull(spot.room, "open room").joinToString(", ")
        RoomPace.Kind.MIXED -> "More than one kind of room"
        null -> "Room not set"
    }
    val text = kind.replaceFirstChar { it.uppercase() } + (spot.coats?.let { if (it == 1) " • 1 coat" else " • $it coats" } ?: "")
    if (rooms == null) {
        if (spot.kind != null) Note(text)
        return
    }
    var open by rememberSaveable { mutableStateOf(false) }
    TextButton(onClick = { open = !open }, modifier = Modifier.testTag("room_${line.id}")) { Text("$text. ${if (open) "Done" else "Change"}") }
    if (!open) return
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf(RoomPace.Kind.OPEN to "Open", RoomPace.Kind.TIGHT to "Tight", RoomPace.Kind.MIXED to "Some of both").forEach { (k, label) ->
            FilterChip(selected = spot.kind == k, onClick = { rooms.onPick(line, RoomPace.Pick(kind = k)) }, label = { Text(label) }, modifier = Modifier.testTag("room_${k.key}_${line.id}"))
        }
    }
    if (spot.coats != null) FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        (1..4).forEach { n ->
            FilterChip(selected = spot.coats == n, onClick = { rooms.onPick(line, RoomPace.Pick(coats = n)) }, label = { Text(if (n == 1) "1 coat" else "$n coats") }, modifier = Modifier.testTag("coats_${n}_${line.id}"))
        }
    }
}

/** The three numbers behind the room and coat hours, his to change. */
@Composable
internal fun RoomNumbers(now: RoomPace.Numbers, rooms: RoomActions) {
    fun n(v: Double) = EstimateCalculator.formatDecimal(v)
    var open by rememberSaveable { mutableStateOf(false) }
    if (!open) {
        TextButton(onClick = { open = true }, modifier = Modifier.testTag("room_numbers")) { Text("Tight rooms take ${n(now.tightPct)}% longer. Change") }
        return
    }
    var tight by rememberSaveable { mutableStateOf(plain(now.tightPct)) }
    var plank by rememberSaveable { mutableStateOf(plain(now.plankPerHour)) }
    var coats by rememberSaveable { mutableStateOf(now.bookCoats.toString()) }
    NumberField("Tight rooms take this much longer %", tight, "tight_pct") { tight = it }
    NumberField("Plank floor, sq ft per man-hour in an open room", plank, "plank_per_hour") { plank = it }
    NumberField("Coats your Price Book paint hours cover", coats, "book_coats") { coats = it }
    Note("The app's starting numbers are rough. Saved on this phone for every quote.")
    val new = RoomPace.Numbers(tight.toDoubleOrNull() ?: -1.0, plank.toDoubleOrNull() ?: 0.0, coats.toIntOrNull() ?: 0)
    if (new.tightPct in 0.0..300.0 && new.plankPerHour >= 1.0 && new.bookCoats in 1..RoomPace.MAX_COATS && new != now) {
        TextButton(onClick = { open = false; rooms.onNumbers(new) }, modifier = Modifier.testTag("save_room_numbers")) { Text("Save") }
    }
    TextButton(onClick = { open = false }) { Text("Cancel") }
}
