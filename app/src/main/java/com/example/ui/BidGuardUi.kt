package com.example.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.EstimateEntity
import com.example.domain.BidGuard
import com.example.domain.EstimateCalculator
import kotlinx.coroutines.delay

/** Jobs close to their bid's hours or past them. Counts clocks that are still running, once a minute. */
@Composable
internal fun rememberHoursAlerts(estimates: List<EstimateEntity>, viewModel: JobSiteViewModel): List<BidGuard.HoursAlert> {
    val labor by viewModel.laborEntries.collectAsState()
    val changeOrders by viewModel.changeOrders.collectAsState()
    val quotedHours by viewModel.estimatedLaborHoursByEstimate.collectAsState()
    val answered by viewModel.noExtraWork.collectAsState()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(60_000L) } }
    return remember(estimates, labor, changeOrders, quotedHours, answered, now) {
        BidGuard.hoursAlerts(estimates, labor, changeOrders, quotedHours, answered, now)
    }
}

@Composable
internal fun HoursAlertCard(
    alert: BidGuard.HoursAlert,
    onExtraWork: (title: String, reason: String) -> Unit,
    onNoExtraWork: () -> Unit,
    onOpenJob: (() -> Unit)? = null
) {
    var writing by rememberSaveable(alert.estimateId) { mutableStateOf(false) }
    Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
        shape = MaterialTheme.shapes.large,
        modifier = Modifier.fillMaxWidth().testTag("hours_alert_${alert.estimateId}")
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (onOpenJob != null) Text(alert.jobTitle, style = MaterialTheme.typography.labelLarge)
            if (alert.askAboutExtra) {
                Text(
                    if (alert.over > 0.005) "${formatHours(alert.over)} hours over the ${formatHours(alert.quoted)} in the bid"
                    else "${formatHours(alert.clocked)} of the ${formatHours(alert.quoted)} hours in the bid are used",
                    style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold
                )
                Text(
                    "Is anyone doing work that isn't in the quote? Send it to the office now. You can only bill for it if they approve a change order.",
                    style = MaterialTheme.typography.bodyMedium
                )
            }
            alert.unapproved.forEach { co ->
                Text(
                    "${formatHours(co.hours)} hours are on ${co.coNumber}, and the office hasn't approved it. You can't bill for them until they do.",
                    style = MaterialTheme.typography.bodyMedium, fontWeight = if (alert.askAboutExtra) null else FontWeight.SemiBold
                )
            }
            if (alert.askAboutExtra) {
                Button(onClick = { writing = true }, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("hours_alert_yes")) {
                    Text("Yes, there's extra work")
                }
                OutlinedButton(onClick = onNoExtraWork, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("hours_alert_no")) {
                    Text("No, it's all in the quote", color = MaterialTheme.colorScheme.onErrorContainer)
                }
            }
            if (onOpenJob != null) TextButton(onClick = onOpenJob) { Text("Open the job", color = MaterialTheme.colorScheme.onErrorContainer) }
        }
    }
    if (writing) {
        FileChangeOrderDialog(
            onFile = { title, reason -> writing = false; onExtraWork(title, reason) },
            onDismiss = { writing = false },
            note = "It goes to the office as pending. Once it's in, clock into it so its hours stay apart from the bid.",
            confirm = "Send to the office"
        )
    }
}

/** Shown over the invoice's save button. It warns; the invoice can still be saved. */
@Composable
internal fun OverBidWarning(over: BidGuard.OverBid) {
    fun money(v: java.math.BigDecimal) = EstimateCalculator.formatCurrency(v)
    Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth().testTag("over_bid_warning")
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("${money(over.over)} more than the client agreed to", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(
                "Bid ${money(over.bid)}" +
                    (if (over.approvedChangeOrders.signum() > 0) " plus ${money(over.approvedChangeOrders)} in approved change orders" else ", with no approved change orders") +
                    ". This brings the job's invoices to ${money(over.billed)}.",
                style = MaterialTheme.typography.bodyMedium
            )
            Text(
                if (over.pendingCount > 0) {
                    "The office hasn't approved ${over.pendingCount} change order${if (over.pendingCount == 1) "" else "s"} (${money(over.pendingTotal)}) yet. Get their yes before you send this."
                } else "If there was extra work, the office has to approve a change order for it before you send this.",
                style = MaterialTheme.typography.bodyMedium
            )
        }
    }
}
