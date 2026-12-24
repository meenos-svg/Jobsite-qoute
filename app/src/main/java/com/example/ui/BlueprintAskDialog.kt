package com.example.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.domain.BlueprintAnswers
import com.example.domain.DeckFacts

/**
 * The questions the blueprint asks before it draws (Phillip, 21 Dec: "add it to ask questions for the cad after it
 * reads the quote"). Each starts on his rule or the quote's value, so Draw with no changes is "ok" to all of them.
 * With "Save my answers" on, any answer that isn't his rule yet becomes one.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BlueprintAskDialog(
    facts: DeckFacts,
    stairs: Boolean,
    /** The main level's width (along the house) and depth (out from it), as read from the quote. */
    widthFt: Double = 0.0,
    depthFt: Double = 0.0,
    attached: Boolean = true,
    /** Levels whose beams carry posts: (index, name, posts per beam set in the plan or null, rough guess). */
    beamLevels: List<BeamAsk> = emptyList(),
    /** Levels whose place on the overall plan has to be asked: (index, name, on the house). */
    placeLevels: List<PlaceAsk> = emptyList(),
    /** The level the others are placed from. */
    firstLevel: String = "",
    onDraw: (BlueprintAnswers, Boolean) -> Unit,
    onClose: () -> Unit
) {
    var a by remember { mutableStateOf(BlueprintAnswers.from(facts)) }
    var sections by remember { mutableStateOf(a.railSectionsFt.joinToString(", ")) }
    var gap by remember { mutableStateOf(DeckBlueprintText.n(a.balusterGapIn)) }
    var save by remember { mutableStateOf(true) }
    var posts by remember { mutableStateOf(beamLevels.associate { it.index to (it.set?.toString() ?: "") }) }
    var far by remember { mutableStateOf(emptyMap<Int, String>()) }
    val farOk = far.values.all { it.isBlank() || it.trim().toDoubleOrNull() != null }
    val postsOk = beamLevels.all { b -> posts[b.index]?.toIntOrNull()?.let { it in 2..20 } == true }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Before I draw it") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (attached && widthFt > 0 && depthFt > 0 && widthFt != depthFt) {
                    val n = DeckBlueprintText::n
                    Text("The house is along the", style = MaterialTheme.typography.titleSmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        FilterChip(!a.swapSides, { a = a.copy(swapSides = false) }, { Text("${n(widthFt)} ft side") })
                        FilterChip(a.swapSides, { a = a.copy(swapSides = true) }, { Text("${n(depthFt)} ft side") })
                    }
                    Text("That side has the ledger and sits at the top of the drawing.", style = MaterialTheme.typography.bodySmall)
                }
                if (beamLevels.isNotEmpty()) {
                    Text("Posts under each beam", style = MaterialTheme.typography.titleSmall)
                    Text("Your call from the span chart for the load. Not a rule: it's asked every job.", style = MaterialTheme.typography.bodySmall)
                    for (b in beamLevels) OutlinedTextField(posts[b.index].orEmpty(), { t ->
                        posts = posts + (b.index to t)
                        a = a.copy(beamPosts = posts.mapNotNull { (k, v) -> v.toIntOrNull()?.takeIf { it in 2..20 }?.let { k to it } }.toMap())
                    }, label = { Text(b.name) }, placeholder = { Text("rough guess ${b.guess}") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                }
                for (l in placeLevels) {
                    val at = a.places[l.index]
                    Text("Where is ${l.name} from $firstLevel?", style = MaterialTheme.typography.titleSmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for ((word, label) in listOfNotNull("left" to "Left of it", "right" to "Right of it", if (l.attached) null else "front" to "In front of it", "over" to "Over or under it"))
                            FilterChip(at?.side == word, {
                                far = far - l.index
                                a = a.copy(places = if (at?.side == word) a.places - l.index else a.places + (l.index to BlueprintAnswers.LevelPlace(word)))
                            }, { Text(label) })
                    }
                    if (at != null) OutlinedTextField(far[l.index].orEmpty(), { t ->
                        far = far + (l.index to t)
                        a = a.copy(places = a.places + (l.index to at.copy(ft = t.trim().toDoubleOrNull())))
                    }, label = { Text(if (at.side == "over") "Its left end, ft to the right" else "Space between them, ft") },
                        placeholder = { Text(if (at.side == "over") "blank: lined up" else "blank: what the stairs take, or touching") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    else Text("Left and right as you stand in the yard looking at the house. Skip it and the overall plan says it isn't set.", style = MaterialTheme.typography.bodySmall)
                }
                Text("Structural posts (hold up the beams; rail posts are separate)", style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(a.structuralPost >= 6, { a = a.copy(structuralPost = 6) }, { Text("6x6 for every structural post") })
                    FilterChip(a.structuralPost < 6, { a = a.copy(structuralPost = 4) }, { Text("4x4 when short enough") })
                }
                Text("Rail sections (ft)", style = MaterialTheme.typography.titleSmall)
                OutlinedTextField(sections, { sections = it; a = a.copy(railSectionsFt = BlueprintAnswers.sections(it) ?: a.railSectionsFt) },
                    singleLine = true, modifier = Modifier.fillMaxWidth())
                Text("Fewest sections the longest allows, all cut the same length so it looks intended (19 ft = 3 at 6'-4\", cut from 8 ft).",
                    style = MaterialTheme.typography.bodySmall)
                Text("Baluster gap (in)", style = MaterialTheme.typography.titleSmall)
                OutlinedTextField(gap, { gap = it; it.toDoubleOrNull()?.takeIf { g -> g in 1.0..4.0 }?.let { g -> a = a.copy(balusterGapIn = g) } },
                    singleLine = true, modifier = Modifier.fillMaxWidth())
                Text("Never over the ${DeckBlueprintText.n(facts.balusterMaxGapIn)} in code gap.", style = MaterialTheme.typography.bodySmall)
                if (stairs) {
                    Text("Stairs come off the", style = MaterialTheme.typography.titleSmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for ((word, label) in listOf("front" to "Front (away from house)", "left" to "Left side", "right" to "Right side"))
                            FilterChip(a.stairSide == word, { a = a.copy(stairSide = word) }, { Text(label) })
                    }
                    Text("Left and right as you stand in the yard looking at the house.", style = MaterialTheme.typography.bodySmall)
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(save, { save = it })
                    Text("Save my answers as my deck rules", style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = { TextButton(onClick = { onDraw(a, save) }, enabled = postsOk && farOk) { Text("Draw it") } },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } }
    )
}

/** One level whose place the blueprint asks about. */
data class PlaceAsk(val index: Int, val name: String, val attached: Boolean)

/** One beam the blueprint asks about. */
data class BeamAsk(val index: Int, val name: String, val set: Int?, val guess: Int)

internal object DeckBlueprintText {
    fun n(v: Double): String = if (v % 1.0 == 0.0) v.toInt().toString() else v.toString()
}
