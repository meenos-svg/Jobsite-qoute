package com.example

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import com.example.data.EstimateLineItemEntity
import com.example.data.GlobalSettings
import com.example.domain.HouseCleaning
import com.example.domain.JobSupplies
import com.example.domain.QuoteLaborCheck
import com.example.ui.LaborCheckDialog
import com.example.ui.SupplyActions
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
class SuppliesUiTest {
    @get:Rule val rule = createComposeRule()

    private fun line(id: Long, name: String, qty: Double, unit: String, cost: Double, hours: Double, category: String) =
        EstimateLineItemEntity(id = id, estimateId = 1, category = category, itemName = name, qty = qty, unit = unit, wastePct = 0.0, unitMaterialCost = cost, laborHours = hours)
    private val lines = listOf(line(1, "Tear out old kitchen", 1.0, "each", 0.0, 16.0, "Demo"), line(3, "Dumpster and dump fees", 1.0, "each", 400.0, 3.0, "Demo"), line(2, "2x4x8 studs", 40.0, "board", 4.0, 10.0, "Framing"))
    private val labor = QuoteLaborCheck.check(lines, GlobalSettings(hourlyLaborRate = 65.0), emptyList(), emptyMap(), 0.0)!!.copy(supplies = JobSupplies.check(lines, "", emptyList(), 1))
    private val did = mutableListOf<String>()
    private val actions = SupplyActions(onAdd = { n -> did += n.joinToString("+") { it.kind.name } }, onSkip = { did += it }, onAddCleaning = { c, typed -> did += "${c.laborHours} ${c.unitMaterialCost} $typed" })

    /** Set SCREEN_DIR to save a picture. */
    private fun picture(name: String) {
        val dir = System.getenv("SCREEN_DIR") ?: return
        rule.waitForIdle()
        val v = android.view.inspector.WindowInspector.getGlobalWindowViews().last()
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { v.draw(Canvas(b)) }
        File(dir, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun show() = rule.setContent { JobSiteQuoteTheme { LaborCheckDialog("Kitchen", labor, showMoney = true, onSetCrewCost = {}, onSend = {}, onGoBack = {}, supplies = actions) } }

    @Test
    fun bladesAndBagsAreOneTap() {
        show()
        rule.onNodeWithText("Something's missing").assertExists()
        picture("supplies")
        rule.onNodeWithTag("add_supply_SAW").performScrollTo().performClick()
        rule.onNodeWithTag("skip_supply_BAGS").performScrollTo().performClick()
        rule.onNodeWithTag("add_all_supplies").performScrollTo().performClick()
        assertEquals(listOf("SAW", "supply:1:BAGS", "SAW+SAWZALL+BAGS"), did)
    }

    @Test
    fun theCleanerStartsFromAnEstimateHeCanChange() {
        show()
        rule.onNodeWithTag("clean_hours").assertDoesNotExist()
        rule.onNodeWithTag("offer_cleaner").performScrollTo().performClick()
        rule.onNodeWithTag("clean_sqft").performScrollTo().performTextReplacement("1000")
        rule.onNodeWithTag("dust_HEAVY").performScrollTo().performClick()
        picture("cleaner")
        rule.onNodeWithText("Never mix bleach", substring = true).assertExists()
        rule.onNodeWithTag("clean_BLEACH").performScrollTo().performClick()
        rule.onNodeWithText("Never mix bleach", substring = true).assertDoesNotExist()
        rule.onNodeWithTag("add_cleaner").performScrollTo()
        picture("cleaner-2")
        rule.onNodeWithTag("add_cleaner").performClick()
        rule.onNodeWithTag("clean_hours").performScrollTo().performTextReplacement("6")
        rule.onNodeWithTag("add_cleaner").performScrollTo().performClick()
        val cost = HouseCleaning.Supply.entries.sumOf { it.price } - HouseCleaning.Supply.BLEACH.price
        assertEquals(listOf("10.0 $cost false", "6.0 $cost true"), did)
    }
}
