package com.example.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.domain.EstimateCalculator
import com.example.domain.RateSwitch

/** Asks once whether to move the company to the new hourly rate. */
@Composable
fun RateSwitchDialog(plumbingRate: Double, onSwitch: () -> Unit, onKeep: () -> Unit) {
    fun rate(v: Double) = "\$${EstimateCalculator.formatDecimal(v)}"
    AlertDialog(
        // Tapping outside isn't an answer
        onDismissRequest = {},
        title = { Text("Charge ${rate(RateSwitch.NEW)} an hour now?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("New quotes will charge ${rate(RateSwitch.NEW)} an hour, and ${rate(plumbingRate)} for plumbing.")
                Text("Quotes you already made stay at ${rate(RateSwitch.OLD)}. Jobs billed by the hour use the new rates on their next invoice.")
            }
        },
        confirmButton = { Button(onClick = onSwitch, modifier = Modifier.testTag("rate_switch_yes")) { Text("Switch to ${rate(RateSwitch.NEW)}") } },
        dismissButton = { TextButton(onClick = onKeep, modifier = Modifier.testTag("rate_switch_no")) { Text("Keep ${rate(RateSwitch.OLD)}") } }
    )
}
