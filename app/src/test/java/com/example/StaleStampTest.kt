package com.example

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Surface
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.example.data.EstimateEntity
import com.example.ui.EstimateListSummary
import com.example.ui.EstimateSwitcherCard
import com.example.ui.theme.JobSiteQuoteTheme
import java.math.BigDecimal
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h891dp")
class StaleStampTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()

    private val day = 86_400_000L

    @Test
    fun onlyStaleQuotesGetTheStampAndStillOpenOnTap() {
        val now = System.currentTimeMillis()
        var opened = 0L
        val quotes = listOf(
            EstimateEntity(id = 1, projectTitle = "Fresh porch", status = "proposal_sent", updatedAt = now),
            EstimateEntity(id = 2, projectTitle = "Stale shed", status = "proposal_sent", updatedAt = now - 15 * day),
            EstimateEntity(id = 3, projectTitle = "Expired deck", status = "proposal_sent", updatedAt = now, isArchived = true, archivedAt = now),
            EstimateEntity(id = 4, projectTitle = "Old draft", status = "draft", updatedAt = now - 40 * day)
        )
        rule.setContent {
            JobSiteQuoteTheme {
                Surface {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        quotes.forEach { q ->
                            EstimateSwitcherCard(EstimateListSummary(q, 9, BigDecimal("1184.81")), false, true, { opened = it }, {}, {}, {}, { _, _ -> }, {}, {})
                        }
                    }
                }
            }
        }
        val stamped = SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Outdated quote")
        rule.onNodeWithTag("switcher_job_card_2").assert(stamped)
        rule.onNodeWithTag("switcher_job_card_3").assert(stamped)
        rule.onNodeWithTag("switcher_job_card_1").assert(!stamped)
        rule.onNodeWithTag("switcher_job_card_4").assert(!stamped)
        rule.onNodeWithTag("switcher_job_card_2").performClick()
        assertEquals(2L, opened)
    }
}
