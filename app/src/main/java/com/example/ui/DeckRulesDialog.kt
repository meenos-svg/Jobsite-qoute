package com.example.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.data.DeckRulesStore
import com.example.domain.DeckFacts
import kotlinx.coroutines.launch

/**
 * JobSite's own deck rules (24 Dec: the deck check no longer reads them from Verax). One box per rule, starting on the
 * value in use. A value the check can't read, or that breaks a limit, is flagged and the built-in value stays.
 */
@Composable
fun DeckRulesDialog(onDone: () -> Unit) {
    val scope = rememberCoroutineScope()
    val built = remember { DeckFacts.allRules(DeckFacts.DEFAULT).toMap() }
    var current by remember { mutableStateOf(DeckRulesStore.facts()) }
    var texts by remember { mutableStateOf(DeckFacts.allRules(current).associate { (name, c) -> name to c.text }) }
    var note by remember { mutableStateOf<String?>(null) }
    val rows = DeckFacts.allRules(DeckFacts.DEFAULT)

    fun save() {
        for ((name, c) in rows) {
            val t = texts[name].orEmpty().trim()
            when {
                t.isEmpty() || t == built[name]?.text -> DeckRulesStore.reset(c.thing, c.kind)
                t != DeckFacts.allRules(current).toMap()[name]?.text -> DeckRulesStore.put(DeckFacts.Card(c.thing, c.kind, t))
            }
        }
        current = DeckRulesStore.facts()
    }

    AlertDialog(
        onDismissRequest = onDone,
        title = { Text("Deck rules") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Kept in JobSite on this phone. Blank = the built-in value.", style = MaterialTheme.typography.bodySmall)
                note?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
                val inUse = DeckFacts.allRules(current).toMap()
                for ((name, c) in rows) {
                    val typed = texts[name].orEmpty()
                    // flag a saved value the check couldn't use (it fell back to the built-in)
                    val ignored = DeckRulesStore.load().any { it.thing == c.thing && it.kind == c.kind } && name !in current.fromVeraxNames
                    OutlinedTextField(
                        value = typed,
                        onValueChange = { t -> texts = texts + (name to t) },
                        label = { Text(name.replaceFirstChar { it.uppercase() }) },
                        supportingText = {
                            Text(
                                when {
                                    ignored -> "Can't use that value: using the built-in ${built[name]?.text}"
                                    inUse[name]?.text != built[name]?.text -> "Yours. Built-in: ${built[name]?.text}"
                                    else -> "Built-in"
                                }
                            )
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = {
                        DeckRulesStore.resetAll(); current = DeckRulesStore.facts()
                        texts = DeckFacts.allRules(current).associate { (name, c) -> name to c.text }
                        note = "All rules back to built-in."
                    }) { Text("All built-in") }
                    TextButton(onClick = {
                        scope.launch {
                            val cards = com.example.data.LocalAi.veraxDeckCards()
                            note = if (cards == null) "Verax didn't answer. Open Verax with its Local API on, then try again."
                            else "Copied ${DeckRulesStore.importOnce(cards, force = true)} rule(s) from Verax (yours here were kept)."
                            current = DeckRulesStore.facts()
                            texts = DeckFacts.allRules(current).associate { (name, c) -> name to c.text }
                        }
                    }) { Text("Copy from Verax") }
                }
            }
        },
        confirmButton = { TextButton(onClick = { save(); onDone() }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDone) { Text("Cancel") } }
    )
}
