package com.example

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.example.data.EstimateLineItemEntity
import com.example.data.GlobalSettings
import com.example.domain.JobGaps
import com.example.domain.QuoteLaborCheck
import com.example.ui.LaborCheckDialog
import com.example.ui.GapActions
import com.example.ui.theme.JobSiteQuoteTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w320dp-h891dp-night-xxhdpi")
class GapsUiTest {
    @get:Rule val rule = createComposeRule()

    private fun line(id: Long, name: String, qty: Double, unit: String, cost: Double, hours: Double) =
        EstimateLineItemEntity(id = id, estimateId = 1, category = "General", itemName = name, qty = qty, unit = unit, wastePct = 0.0, unitMaterialCost = cost, laborHours = hours)
    private val lines = listOf(line(1, "Aluminum Gutter 10-ft", 14.0, "each", 12.0, 12.0), line(2, "36-in Base Cabinet", 6.0, "each", 250.0, 9.0))
    private val labor = QuoteLaborCheck.check(lines, GlobalSettings(hourlyLaborRate = 65.0), emptyList(), emptyMap(), 0.0)!!.copy(gaps = JobGaps.check(lines, "", emptyList(), 1))
    private val did = mutableListOf<String>()
    private val actions = GapActions(onAdd = { n -> did += "add " + n.joinToString("+") { it.key.substringAfterLast(":") } }, onSkip = { did += "skip " + it.joinToString("+") { k -> k.substringAfterLast(":") } })

    /** Set SCREEN_DIR to save a picture. */
    private fun picture(name: String) {
        val dir = System.getenv("SCREEN_DIR") ?: return
        rule.waitForIdle()
        val v = android.view.inspector.WindowInspector.getGlobalWindowViews().last()
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { v.draw(Canvas(b)) }
        File(dir, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun show(gaps: GapActions?) = rule.setContent { JobSiteQuoteTheme { LaborCheckDialog("Kitchen", labor, showMoney = true, onSetCrewCost = {}, onSend = {}, onGoBack = {}, gaps = gaps) } }

    @Test
    fun eachTradeOpensUpAndEachThingIsOneTap() {
        show(actions)
        rule.onNodeWithText("Something's missing").assertExists()
        picture("gaps")
        rule.onNodeWithTag("see_gaps_GUTTERS").performScrollTo().performClick()
        rule.onNodeWithTag("add_gap:1:gutter-hangers").performScrollTo().performClick()
        picture("gaps-open")
        rule.onNodeWithTag("skip_gap:1:elbows").performScrollTo().performClick()
        rule.onNodeWithTag("add_gaps_GUTTERS").performScrollTo().performClick()
        rule.onNodeWithTag("skip_gaps_JOB").performScrollTo().performClick()
        // A countertop is his to pick, so there's nothing to add for him
        rule.onNodeWithTag("see_gaps_KITCHEN").performScrollTo().performClick()
        rule.onNodeWithTag("add_gap:1:counter").assertDoesNotExist()
        assertEquals(listOf("add gutter-hangers", "skip elbows", "add gutter-hangers+downspouts+elbows+gutter-ends+out-gutters", "skip setup+drive"), did)
    }

    @Test
    fun aLockedQuoteOnlyShowsThem() {
        show(null)
        rule.onNodeWithTag("see_gaps_GUTTERS").performScrollTo().performClick()
        rule.onNodeWithTag("add_gap:1:gutter-hangers").assertDoesNotExist()
        rule.onNodeWithTag("skip_gaps_GUTTERS").assertDoesNotExist()
    }
}
