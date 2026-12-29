package com.example

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.example.data.EstimateEntity
import com.example.data.GlobalSettings
import com.example.data.LaborEntryEntity
import com.example.domain.BidGuard
import com.example.domain.JobChangeOrdersSummary
import com.example.ui.HoursAlertCard
import com.example.ui.TmInvoicePanel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.math.BigDecimal

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class BidGuardUiTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun yesWritesUpTheExtraWorkAndNoIsSaved() {
        var filed: Pair<String, String>? = null
        var no = 0
        val alert = BidGuard.HoursAlert(1, "Back deck", 43.0, 40.0, askAboutExtra = true, unapproved = listOf(BidGuard.Unapproved("CO-1", 6.0)))
        compose.setContent { HoursAlertCard(alert, { t, r -> filed = t to r }, { no++ }, onOpenJob = {}) }
        compose.onNodeWithText("3.00 hours over the 40.00 in the bid").assertExists()
        compose.onNodeWithText("6.00 hours are on CO-1", substring = true).assertExists()
        compose.onNodeWithTag("hours_alert_no").performClick()
        compose.onNodeWithTag("hours_alert_yes").performClick()
        compose.onNodeWithTag("clock_co_title").performTextInput("Move the outlet")
        compose.onNodeWithTag("clock_co_reason").performTextInput("Client asked")
        compose.onNodeWithText("Send to the office").performClick()
        compose.runOnIdle { assertEquals("Move the outlet" to "Client asked", filed); assertEquals(1, no) }
    }

    @Test
    fun invoiceOverTheBidWarnsButStillSaves() {
        val job = EstimateEntity(id = 1, projectTitle = "Back deck")
        val start = System.currentTimeMillis() - 10 * 3_600_000L
        val agreed = JobChangeOrdersSummary(originalBidTotal = BigDecimal("500.00"))
        var saved = false
        compose.setContent {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                TmInvoicePanel(
                    job, GlobalSettings(hourlyLaborRate = 65.0),
                    listOf(LaborEntryEntity(estimateId = 1, workerUid = "a", workerName = "Mike", startedAt = start, endedAt = start + 10 * 3_600_000L)),
                    emptyList(), {}, overBid = { BidGuard.overBid(job, it, emptyList(), agreed) }, onGeneratePdf = { saved = true }
                )
            }
        }
        compose.onNodeWithText("$150.00 more than the client agreed to").performScrollTo().assertExists()
        compose.onNodeWithTag("tm_invoice_generate_pdf").performScrollTo().assertIsEnabled().performClick()
        compose.runOnIdle { assertTrue(saved) }
    }
}
