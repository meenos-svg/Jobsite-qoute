package com.example

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.example.data.ProjectPhotoEntity
import com.example.domain.RoomPhotos
import com.example.domain.WalkBuilder
import com.example.domain.WalkSheet
import com.example.domain.WalkSheet.F
import com.example.ui.OwnWork
import com.example.ui.WalkPhotos
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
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
            WalkThroughContent("Smith", WalkSheet(), { saved = it }, { WalkBuilder.build(it) }, { s, _ -> added = s }, {}, {}, {})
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
            WalkThroughContent("", WalkSheet(), { saved = it }, { WalkBuilder.build(it) }, { _, _ -> }, {}, {}, listen = { it("kitchen is 12 by 14") })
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

    @Test
    fun picturesStayWithTheirRoom() {
        val sheet = WalkSheet().addRoom("Kitchen").addRoom("Hall")
        val (kitchen, hall) = sheet.rooms
        fun pic(id: Long, caption: String) = ProjectPhotoEntity(id = id, estimateId = 1, filePath = "", caption = caption)
        val all = listOf(pic(1, "Kitchen: rot under the window"), pic(2, "Hall"), pic(3, ""), pic(4, "").copy(lineItemId = 9))
        val tags = mapOf(1L to RoomPhotos.Tag(kitchen.id, "Kitchen"), 2L to RoomPhotos.Tag(hall.id, "Hall"))
        val filed = mutableListOf<Pair<List<Long>, String?>>()
        val photos = WalkPhotos(all, tags, file = { p, r -> filed += p.map { it.id } to r?.name })
        rule.setContent { WalkThroughContent("", sheet, {}, { WalkBuilder.build(it) }, { _, _ -> }, {}, {}, {}, photos = photos) }
        rule.onNodeWithTag("walk_photo_1").performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("walk_photo_2").assertDoesNotExist()
        rule.onNodeWithText("1 picture").performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("walk_sort_photos").performScrollTo().performClick()
        rule.onNodeWithTag("walk_loose_4").assertDoesNotExist()
        rule.onNodeWithTag("walk_loose_3").performClick()
        rule.onNodeWithTag("walk_sort_done").performClick()
        assertEquals(listOf(listOf(3L) to "Kitchen"), filed)
    }

    @Test
    fun hisOwnWorkIsAddedOnceAndOneTapInTheNextRoom() {
        var saved = WalkSheet()
        rule.setContent {
            var kinds by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(emptyList<WalkSheet.OwnKind>()) }
            WalkThroughContent("", WalkSheet().addRoom("Living room"), { saved = it }, { WalkBuilder.build(it) }, { _, _ -> }, {}, {}, {},
                ownWork = OwnWork(kinds, { kinds = kinds + WalkSheet.OwnKind(it) }, { n -> kinds = kinds.filterNot { it.name == n } }))
        }
        rule.onNodeWithTag("walk_own_name").performScrollTo().performTextInput("Crown molding")
        rule.onNodeWithTag("walk_own_add").performScrollTo().performClick()
        rule.onNodeWithTag("walk_box_How much").performScrollTo().performTextInput("40")
        rule.onNodeWithTag("walk_box_Labor hours").performScrollTo().performTextInput("4")
        rule.onNodeWithTag("walk_kind_Crown molding").assertDoesNotExist()
        assertEquals(WalkSheet.Own("Crown molding", qty = "40", hours = "4"), saved.rooms[0].own.single())
        rule.onNodeWithTag("walk_add_Hall").performScrollTo().performClick()
        rule.onNodeWithTag("walk_kind_Crown molding").performScrollTo().performClick()
        assertEquals("Crown molding", saved.rooms[1].own.single().name)
        assertEquals("40", saved.rooms[0].own.single().qty)
        rule.onNodeWithTag("walk_own_Crown molding").performScrollTo().performClick()
        assertEquals(false, saved.rooms[1].own.single().on)
    }

    @Test
    fun lookingAtEverythingAndADoorByTapping() {
        var saved = WalkSheet()
        rule.setContent { WalkThroughContent("", WalkSheet().addRoom("Living room"), { saved = it }, { WalkBuilder.build(it) }, { _, _ -> }, {}, {}, {}) }
        rule.onNodeWithTag("walk_look").performScrollTo().performClick()
        repeat(3) { rule.onNodeWithTag("walk_replace_Outlets").performScrollTo().performClick() }
        rule.onNodeWithTag("walk_ok_Lights").performScrollTo().performClick()
        assertEquals(WalkSheet.Look(replace = 3), saved.rooms[0].look["Outlets"])
        rule.onNodeWithTag("walk_task_OPENINGS").performScrollTo().performClick()
        rule.onNodeWithTag("walk_add_door").performScrollTo().performClick()
        rule.onNodeWithText("Interior door").performScrollTo().performClick()
        rule.onNodeWithText("80 in tall").performScrollTo().performClick()
        rule.onNodeWithTag("walk_swing_left").performScrollTo().performClick()
        rule.onNodeWithTag("walk_door_again_0").performScrollTo().performClick()
        assertEquals(List(2) { WalkSheet.Door("interior", "", "80", "left") }, saved.rooms[0].doors)
        // a 78 in door there now: yes is stock and more framing, no is custom
        rule.onAllNodesWithTag("walk_box_Height now (in)")[0].performScrollTo().performTextInput("78")
        assertTrue(saved.rooms[0].doors[0].grows)
        rule.onNodeWithTag("walk_expand_no").performScrollTo().performClick()
        assertTrue(saved.rooms[0].doors[0].let { it.custom && it.height == "78" && !it.grows })
        rule.onNodeWithTag("walk_cut").performScrollTo().performClick()
        assertTrue(saved.rooms[0].doors[0].let { it.cut && it.height == "80" && !it.grows })
        rule.onNodeWithTag("walk_expand_yes").performScrollTo().performClick()
        assertTrue(saved.rooms[0].doors[0].let { it.height == "80" && it.grows })
        rule.onNodeWithTag("walk_wall_brick").performScrollTo().performClick()
        rule.onNodeWithTag("walk_box_Lintel: what it is, size and length").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("New outlet (3)").performScrollTo().assertIsDisplayed()
    }

    @Test
    fun theSizeThereNowMovesOutOfTheNewDoor() {
        var saved = WalkSheet(listOf(WalkSheet.Room("Living room", setOf(WalkSheet.Task.OPENINGS), doors = listOf(WalkSheet.Door("exterior", "32", "78")))))
        rule.setContent { WalkThroughContent("", saved, { saved = it }, { WalkBuilder.build(it) }, { _, _ -> }, {}, {}, {}) }
        rule.onNodeWithTag("walk_that_is_now").performScrollTo().performClick()
        assertEquals("78" to "", saved.rooms[0].doors[0].let { it.nowHeight to it.height })
        rule.onNodeWithTag("walk_expand_yes").performScrollTo().performClick()
        assertTrue(saved.rooms[0].doors[0].let { it.height == "80" && it.grows })
    }

    @Test
    fun onlyPatchesTakesTheWholeWallsOff() {
        var saved = WalkSheet(listOf(WalkSheet.Room("Living room", setOf(WalkSheet.Task.DRYWALL), mapOf(F.SIZE.name to "12x14", F.HEIGHT.name to "8", F.DW_WALLS.name to WalkSheet.YES, F.DW_PATCH.name to "40"))))
        assertTrue(WalkBuilder.build(saved).headsUp.any { "only patches" in it })
        rule.setContent { WalkThroughContent("", saved, { saved = it }, { WalkBuilder.build(it) }, { _, _ -> }, {}, {}, {}) }
        rule.onNodeWithTag("walk_only_patches").performScrollTo().performClick()
        assertTrue(!saved.rooms[0].on(F.DW_WALLS) && saved.rooms[0][F.DW_PATCH] == "40")
        assertTrue(WalkBuilder.build(saved).headsUp.none { "only patches" in it })
    }

    /** Phones with the display set large are about this narrow. */
    @Test
    @Config(sdk = [36], qualifiers = "w320dp-h891dp-xhdpi")
    @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    fun noBoxNameIsCutShort() {
        fun door(wall: String) = WalkSheet.Door("exterior", "36", "80", nowWidth = "32", nowHeight = "78", above = wall, moveElectrical = true)
        val sheet = WalkSheet(listOf(WalkSheet.Room("Living room", WalkSheet.Task.entries.toSet(), doors = listOf(door("framed"), door("brick"), door("brick").copy(width = "32", cut = true)),
            look = mapOf("Outlets" to WalkSheet.Look(replace = 1)), own = listOf(WalkSheet.Own("Hearth"))))).with(WalkSheet.Job.HAUL, "Dumpster")
        rule.setContent { com.example.ui.theme.JobSiteQuoteTheme { WalkThroughContent("", sheet, {}, { WalkBuilder.build(it) }, { _, _ -> }, {}, {}, {}) } }
        rule.onNodeWithTag("walk_look").performScrollTo().performClick()
        val cut = rule.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult), useUnmergedTree = true).fetchSemanticsNodes().flatMap { node ->
            val out = mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
            node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(out)
            out.filter { t -> t.lineCount > 0 && (t.isLineEllipsized(t.lineCount - 1) || t.getLineEnd(t.lineCount - 1, true) < t.layoutInput.text.trimEnd().length) }.map { it.layoutInput.text.text }
        }
        assertEquals(emptyList<String>(), cut.distinct())
    }
}
