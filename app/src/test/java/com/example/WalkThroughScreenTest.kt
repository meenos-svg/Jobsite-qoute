package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.example.domain.WalkBuilder
import com.example.domain.WalkSheet
import com.example.domain.WalkSheet.F
import com.example.ui.WalkThroughContent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h891dp")
class WalkThroughScreenTest {
    @get:Rule val rule = createComposeRule()

    @Test
    fun aRoomGetsFilledInAndPutOnTheQuote() {
        var saved = WalkSheet()
        var added: WalkSheet? = null
        rule.setContent {
            WalkThroughContent("Smith", WalkSheet(), { saved = it }, { WalkBuilder.build(it) }, { added = it }, {}, {}, {})
        }
        rule.onNodeWithTag("walk_review").assertIsNotEnabled()
        rule.onNodeWithTag("walk_add_Bathroom").performScrollTo().performClick()
        rule.onNodeWithTag("walk_box_${F.SIZE.label}").performScrollTo().performTextInput("5x8")
        rule.onNodeWithTag("walk_box_${F.HEIGHT.label}").performScrollTo().performTextInput("8")
        rule.onNodeWithTag("walk_task_DRYWALL").performScrollTo().performClick()
        rule.onNodeWithText(F.DW_CEILING.label).performScrollTo().performClick()
        rule.onNodeWithTag("walk_box_Toilet").performScrollTo().performTextInput("reset the old one")
        assertEquals("5x8", saved.rooms.single()[F.SIZE])
        assertTrue(saved.rooms.single().on(F.DW_CEILING))
        rule.onNodeWithTag("walk_review").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Still needed (1)").assertIsDisplayed()
        rule.onNodeWithText("Toilet: reset the old one", substring = true).performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("walk_add_to_quote").performClick()
        assertEquals(saved, added)
    }

    @Test
    fun talkingFillsBoxesAndUndoPutsThemBack() {
        var saved = WalkSheet()
        rule.setContent {
            WalkThroughContent("", WalkSheet(), { saved = it }, { WalkBuilder.build(it) }, {}, {}, {}, listen = { it("kitchen is 12 by 14") })
        }
        rule.onNodeWithTag("walk_add_Kitchen").performScrollTo().performClick()
        rule.onNodeWithTag("walk_box_${F.SIZE.label}").performScrollTo().performTextInput("9x9")
        rule.onNodeWithTag("walk_talk").performClick()
        rule.onNodeWithTag("walk_box_${F.SIZE.label}").assertTextContains("12 x 14")
        assertEquals("12 x 14", saved.rooms.single()[F.SIZE])
        rule.onNodeWithText("Undo").performClick()
        rule.onNodeWithTag("walk_box_${F.SIZE.label}").assertTextContains("9x9")
        assertEquals("9x9", saved.rooms.single()[F.SIZE])
    }
}
