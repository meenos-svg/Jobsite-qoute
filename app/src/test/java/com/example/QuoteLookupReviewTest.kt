package com.example

import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import com.example.data.EstimateLineItemEntity
import com.example.domain.LowesCandidate
import com.example.domain.QuoteLookup
import com.example.ui.QuoteLookupReview
import com.example.ui.theme.JobSiteQuoteTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The list to look over after a whole-quote lookup. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w320dp-h1200dp-xhdpi")
class QuoteLookupReviewTest {
    @get:Rule
    val rule = createComposeRule()

    @Test
    fun pricesCanBeFixedAndAnotherItemPicked() {
        fun line(id: Long, name: String) = EstimateLineItemEntity(id, 1, "Framing", name, 1.0, "each", 0.0, 3.0, 0.0)
        val start = listOf(
            QuoteLookup.Row("a", listOf(line(1, "Stud")), listOf(LowesCandidate("SPF Stud", "6005", 4.25, "", true), LowesCandidate("Fir Stud", "7001", 0.0, "", true))).pick(0),
            QuoteLookup.Row("b", listOf(line(2, "Bead")), listOf(LowesCandidate("Metal Bead", "11822", 0.0, "", false)))
        )
        var rows by mutableStateOf(start)
        rule.setContent {
            JobSiteQuoteTheme { Surface { QuoteLookupReview(rows, listOf("Tile" to "Nothing found"), emptyList(), { r -> rows = rows.map { if (it.id == r.id) r else it } }, {}, {}, {}, {}) } }
        }
        rule.onNodeWithText("From Google. The quote has $3.00.").assertExists()
        rule.onNodeWithText("No price found. Left blank, it stays at $3.00.").assertExists()
        rule.onNodeWithText("Put 1 on the quote").assertIsEnabled()
        rule.onNodeWithTag("lookup_tick_b").performClick()
        rule.onNodeWithText("Put 2 on the quote").assertIsEnabled()
        rule.onNodeWithTag("lookup_price_b").performTextReplacement("x")
        rule.onNodeWithTag("quote_lookup_use").assertIsNotEnabled()
        rule.onNodeWithTag("lookup_others_a").performClick()
        rule.onNodeWithTag("lookup_pick_7001").performClick()
        rule.runOnIdle { assertEquals("7001" to "", rows[0].choice.itemNumber to rows[0].priceText) }
        rule.onNodeWithText("Tile: Nothing found").assertExists()
    }

    @Test
    fun anEmptyPageHasACloseButtonAndBackClosesIt() {
        var closed by mutableStateOf(0)
        rule.setContent { JobSiteQuoteTheme { com.example.ui.QuoteLookupPage(emptyList(), listOf("Drywall" to "Nothing found"), emptyList(), {}, {}, { closed++ }) } }
        rule.onNodeWithTag("quote_lookup_close").assertIsDisplayed().performClick()
        rule.runOnIdle { assertEquals(1, closed) }
        rule.runOnUiThread { @Suppress("DEPRECATION") org.robolectric.shadows.ShadowDialog.getLatestDialog().onBackPressed() }
        rule.runOnIdle { assertEquals(2, closed) }
    }
}
