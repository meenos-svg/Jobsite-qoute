package com.example

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import com.example.data.EstimateLineItemEntity
import com.example.data.GlobalSettings
import com.example.data.RoomPaceStore
import com.example.domain.CheckKind
import com.example.domain.DeckCheckResult
import com.example.domain.QuoteLaborCheck
import com.example.domain.RoomPace
import com.example.ui.DeckCheckDialog
import com.example.ui.LaborCheckDialog
import com.example.ui.RoomActions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w320dp-h891dp")
class RoomPaceUiTest {
    @get:Rule val rule = createComposeRule()

    private val floor = EstimateLineItemEntity(id = 1, estimateId = 1, category = "Flooring", itemName = "Vinyl plank flooring", qty = 336.0, unit = "sq ft", wastePct = 0.0, unitMaterialCost = 3.0, laborHours = 8.5)
    private fun check(title: String) = listOf(floor).let {
        QuoteLaborCheck.check(it, GlobalSettings(hourlyLaborRate = 75.0, laborMarkupPct = 0.0), emptyList(), emptyMap(), 0.0, spots = RoomPace.spots(it, title, ""))!!
    }
    private val picks = mutableListOf<RoomPace.Pick>()
    private var tearOut = 0.0
    private var numbers: RoomPace.Numbers? = null
    private val actions = RoomActions({ _, p -> picks += p }, { tearOut = it }, { numbers = it })

    @Test
    fun floorQuestionsShowUnderTheFlooringCheck() {
        rule.setContent { DeckCheckDialog(DeckCheckResult(labor = check("Smith job"), kind = CheckKind.FLOOR), onApply = {}, onClose = {}, onCheckAs = {}, showMoney = true, rooms = actions) }
        rule.onNodeWithText("Flooring (2 to answer)").assertExists()
        rule.onNodeWithTag("ask_tight_1").performScrollTo().performClick()
        assertEquals(RoomPace.Kind.TIGHT, picks.single().kind)
        rule.onNodeWithTag("ask_tear_out_1").performScrollTo().performClick()
        rule.onNodeWithTag("tear_out_hours").performScrollTo().performTextInput("6")
        rule.onNodeWithTag("add_tear_out").performScrollTo().performClick()
        assertEquals(6.0, tearOut, 0.0)
    }

    @Test
    fun otherChecksOnlyPointToTheQuestions() {
        rule.setContent { DeckCheckDialog(DeckCheckResult(labor = check("Smith job"), kind = CheckKind.DECK), onApply = {}, onClose = {}, onCheckAs = {}, showMoney = true, rooms = actions) }
        rule.onNodeWithText("Flooring (2 to answer)").assertExists()
        rule.onAllNodesWithTag("room_questions").assertCountEquals(0)
    }

    @Test
    fun aBathroomFloorIsOfferedMoreHours() {
        var used = 0.0
        rule.setContent { LaborCheckDialog("Bath", check("Bathroom"), showMoney = true, onSetCrewCost = {}, onSend = {}, onGoBack = {}, onUseHours = { _, h -> used = h }, rooms = actions) }
        rule.onNodeWithText("336 sq ft at 40 an hour is 8.4 hrs, 40% more for a tight room", substring = true).assertExists()
        rule.onNodeWithTag("use_book_hours_1").performScrollTo().performClick()
        assertEquals(11.76, used, 0.001)
        rule.onNodeWithText("Bathroom, tight room. Change").performScrollTo().performClick()
        rule.onNodeWithTag("room_open_1").performScrollTo().performClick()
        assertEquals(RoomPace.Kind.OPEN, picks.single().kind)
        rule.onNodeWithTag("room_numbers").performScrollTo().performClick()
        rule.onNodeWithTag("tight_pct").performScrollTo().performTextReplacement("25")
        rule.onNodeWithTag("save_room_numbers").performScrollTo().performClick()
        assertEquals(25.0, numbers!!.tightPct, 0.0)
    }

    @Test
    fun aLineThatDoesntBelongTakesTwoTapsToRemove() {
        val removed = mutableListOf<Long>(); val kept = mutableListOf<String>()
        val c = check("Bedroom").let { it.copy(fit = com.example.domain.FitCheck.Result(odd = listOf(com.example.domain.FitCheck.Odd(floor, "No tile here.")))) }
        rule.setContent { LaborCheckDialog("Bed", c, showMoney = true, onSetCrewCost = {}, onSend = {}, onGoBack = {}, fit = com.example.ui.FitActions({ removed += it.id }, { kept += it }, { _, _ -> })) }
        rule.onNodeWithTag("remove_1").performScrollTo().performClick()
        assertTrue(removed.isEmpty())
        rule.onNodeWithTag("remove_1").performClick()
        assertEquals(listOf(1L), removed)
        rule.onNodeWithTag("keep_1").performClick()
        assertEquals(1, kept.size)
    }

    @Test
    fun crewCantAnswerForTheOffice() {
        rule.setContent { LaborCheckDialog("Bath", check("Smith job"), showMoney = false, onSetCrewCost = {}, onSend = {}, onGoBack = {}, rooms = actions) }
        rule.onAllNodesWithTag("room_questions").assertCountEquals(0)
        rule.onAllNodesWithTag("room_1").assertCountEquals(0)
    }

    @Test
    fun answersAndNumbersAreKept() {
        val store = RoomPaceStore(ApplicationProvider.getApplicationContext())
        assertEquals(RoomPace.Numbers(), store.numbers())
        store.save(RoomPace.Numbers(25.0, 35.0, 3))
        store.pick(5, RoomPace.Pick(kind = RoomPace.Kind.TIGHT))
        store.pick(5, RoomPace.Pick(coats = 3))
        store.pick(5, RoomPace.Pick(tearOutAnswered = true))
        val again = RoomPaceStore(ApplicationProvider.getApplicationContext())
        assertEquals(RoomPace.Numbers(25.0, 35.0, 3), again.numbers())
        assertEquals(RoomPace.Pick(RoomPace.Kind.TIGHT, 3, true), again.picks().getValue(5))
        again.clearAll()
        assertTrue(again.picks().isEmpty())
    }
}
