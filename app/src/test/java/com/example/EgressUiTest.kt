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
import com.example.domain.EgressChecker
import com.example.domain.EgressPlan
import com.example.domain.EgressPlanReader
import com.example.domain.QuoteLaborCheck
import com.example.ui.DeckCheckDialog
import com.example.ui.EgressPlanDialog
import com.example.ui.LaborCheckDialog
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
class EgressUiTest {
    @get:Rule val rule = createComposeRule()

    private val lines = listOf(EstimateLineItemEntity(id = 1, estimateId = 1, category = "Windows", itemName = "Egress Window Well and Inswing Casement Window", qty = 1.0, unit = "each",
        wastePct = 0.0, unitMaterialCost = 1850.0, laborHours = 16.0, verificationNote = "excavation, cut concrete, and install"))
    private val result = EgressChecker.check(lines, "Sample Client", EgressPlanReader.read(lines, ""))
    private val labor = QuoteLaborCheck.check(lines, GlobalSettings(hourlyLaborRate = 75.0), emptyList(), emptyMap(), 0.0)!!.copy(egress = EgressChecker.gap(result, 1, emptySet()))

    /** Set SCREEN_DIR to save a picture. */
    private fun picture(name: String) {
        val dir = System.getenv("SCREEN_DIR") ?: return
        rule.waitForIdle()
        val v = android.view.inspector.WindowInspector.getGlobalWindowViews().last()
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        rule.runOnUiThread { v.draw(Canvas(b)) }
        File(dir, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun askedBeforeSending() {
        val did = mutableListOf<String>()
        rule.setContent { JobSiteQuoteTheme { LaborCheckDialog("Bedroom", labor, showMoney = true, onSetCrewCost = {}, onSend = {}, onGoBack = {}, fit = com.example.ui.FitActions(onRemove = {}, onKeep = { did += it }, onNotDuplicate = { _, _ -> }), onSeeEgress = { did += "see" }) } }
        rule.onNodeWithText("14 things aren't on this quote", substring = true).assertExists()
        picture("egress-before-sending")
        rule.onNodeWithTag("see_egress").performScrollTo().performClick()
        rule.onNodeWithTag("keep_egress").performScrollTo().performClick()
        assertEquals(listOf("see", "egress:1"), did)
    }

    @Test
    fun theCheckListsThemAndAddsThemInOneTap() {
        var applied = 0
        rule.setContent { JobSiteQuoteTheme { DeckCheckDialog(result, onApply = { applied++ }, onClose = {}) } }
        rule.onNodeWithText("16 → 22 man-hours", substring = true).assertExists()
        picture("egress-check")
        rule.onNodeWithText("Clean gravel for egress well", substring = true).performScrollTo()
        picture("egress-check-2")
        rule.onNodeWithText("Apply egress fixes").performClick()
        assertEquals(1, applied)
    }

    @Test
    fun theJobCanBeChanged() {
        var saved: EgressPlan? = null
        rule.setContent { JobSiteQuoteTheme { EgressPlanDialog(result.egressPlan, onSave = { saved = it }, onUseQuote = {}, onClose = {}) } }
        picture("egress-change")
        rule.onNodeWithTag("egress_block").performClick()
        rule.onNodeWithTag("egress_cutter").performClick()
        rule.onNodeWithTag("egress_ladder").performScrollTo().performClick()
        rule.onNodeWithTag("egress_days_1").performScrollTo().performClick()
        rule.onNodeWithTag("egress_dig").performScrollTo().performTextReplacement("600")
        rule.onNodeWithTag("egress_save").performClick()
        assertEquals(EgressPlan(block = true, cutterHired = true, digPrice = 600.0, digDays = 1.0, stepsBuiltIn = false), saved)
    }
}
