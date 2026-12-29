package com.example

import androidx.compose.material3.Surface
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import com.example.data.PriceBookItemEntity
import com.example.domain.LowesCandidate
import com.example.domain.LowesFind
import com.example.ui.LowesFindResult
import com.example.ui.theme.JobSiteQuoteTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** When Lowe's shows no price, the box says why and takes the one he sees. It never fills one in. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w320dp-h1200dp-xhdpi")
class LowesPriceBoxTest {
    @get:Rule
    val rule = createComposeRule()

    @Test
    fun aMissingPriceCanBeTypedIn() {
        val used = mutableListOf<Pair<String, Double?>>()
        val result = LowesFind(listOf("6005", "7001").map { LowesCandidate("2-in x 4-in x 96-in Stud", it, 0.0, "https://www.lowes.com/pd/x/1", true) })
        val old = PriceBookItemEntity("6005", "Stud", "Framing", "each", 4.25, 0.0, 1_700_000_000_000L, "Manual Entry")
        rule.setContent { JobSiteQuoteTheme { Surface { LowesFindResult(result, "each", mapOf("6005" to old), { item, typed -> used += item.itemNumber to typed }, {}) } } }

        rule.onNodeWithText("hides its price", substring = true).assertExists()
        rule.onNodeWithText("$4.25 per each", substring = true).assertExists()
        rule.onNodeWithText("May be old", substring = true).assertExists()
        rule.onNodeWithTag("use_lowes_7001").performClick()
        rule.onNodeWithTag("lowes_price_6005").performTextReplacement("abc")
        rule.onNodeWithTag("use_lowes_6005").assertIsNotEnabled()
        rule.onNodeWithTag("lowes_price_6005").performTextReplacement("3.98")
        rule.onNodeWithTag("use_lowes_6005").performClick()
        assertEquals(listOf("7001" to null, "6005" to 3.98), used)
    }

    @Test
    fun theCopyButtonCopiesOnlyTheDigits() {
        lateinit var clipboard: androidx.compose.ui.platform.ClipboardManager
        rule.setContent {
            clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
            androidx.compose.foundation.layout.Column {
                com.example.ui.CopyItemNumber("Lowe's #0011822")
                com.example.ui.CopyItemNumber("6005")
                com.example.ui.CopyItemNumber("CUSTOM-0001")
                com.example.ui.CopyItemNumber(null)
            }
        }
        rule.onAllNodes(androidx.compose.ui.test.hasClickAction()).assertCountEquals(2)
        rule.onNodeWithTag("copy_item_6005").performClick()
        rule.runOnIdle { assertEquals("6005", clipboard.getText()?.text) }
        rule.onNodeWithTag("copy_item_0011822").performClick()
        rule.runOnIdle { assertEquals("0011822", clipboard.getText()?.text) }
    }
}
