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
import com.example.data.ProjectPhotoEntity
import com.example.domain.RoomPhotos
import com.example.domain.WalkSheet
import com.example.ui.WalkPhotos
import com.example.ui.WalkThroughContent
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w320dp-h891dp")
class WalkThroughScreenTest {
    @get:Rule val rule = createComposeRule()

    @Test
    fun nameTheRoomTypeWhatsUpPutItOnTheQuote() {
        var saved = WalkSheet()
        var added: Pair<WalkSheet, Boolean>? = null
        rule.setContent { WalkThroughContent("Smith", WalkSheet(), { saved = it }, { s, e -> added = s to e }, {}, {}, {}) }
        rule.onNodeWithTag("walk_to_estimate").assertIsNotEnabled()
        rule.onNodeWithTag("walk_room_name").performTextInput("Mud room")
        rule.onNodeWithTag("walk_room_add").performClick()
        rule.onNodeWithTag("walk_notes").performScrollTo().performTextInput("floor soft by the door")
        rule.onNodeWithTag("walk_add_Kitchen").performScrollTo().performClick()
        // the new room opens empty and the first one keeps its words
        rule.onNodeWithTag("walk_notes").performScrollTo().performTextInput("3 dead outlets")
        assertEquals(listOf("Mud room" to "floor soft by the door", "Kitchen" to "3 dead outlets"), saved.rooms.map { it.name to it.notes })
        rule.onNodeWithTag("walk_open_Mud room").performScrollTo().performClick()
        rule.onNodeWithTag("walk_notes").assertTextContains("floor soft by the door")
        rule.onNodeWithTag("walk_to_estimate").performClick()
        assertEquals(saved to true, added)
        rule.onNodeWithTag("walk_add_to_quote").performClick()
        assertEquals(saved to false, added)
    }

    @Test
    fun talkingAddsToTheRoomAndKeepsWhatWasTyped() {
        var saved = WalkSheet()
        val start = WalkSheet(listOf(WalkSheet.Room("Hall", "two bad studs", "a"), WalkSheet.Room("Den", "", "b")))
        rule.setContent { WalkThroughContent("", start, { saved = it }, { _, _ -> }, {}, {}, listen = { it("ain't got no smoke detector") }) }
        rule.onNodeWithTag("walk_talk").performScrollTo().performClick()
        assertEquals(listOf("two bad studs\nain't got no smoke detector", ""), saved.rooms.map { it.notes })
        rule.onNodeWithTag("walk_notes").assertTextContains("two bad studs\nain't got no smoke detector")
    }

    @Test
    fun aRoomWithWordsTakesTwoTapsToRemove() {
        var saved = WalkSheet(listOf(WalkSheet.Room("Hall", "two bad studs", "a"), WalkSheet.Room("Den", "paint", "b")))
        rule.setContent { WalkThroughContent("", saved, { saved = it }, { _, _ -> }, {}, {}, {}) }
        rule.onNodeWithTag("walk_remove").performScrollTo().performClick()
        assertEquals(2, saved.rooms.size)
        rule.onNodeWithTag("walk_remove").performScrollTo().performClick()
        assertEquals(listOf("Den" to "paint"), saved.rooms.map { it.name to it.notes })
    }

    @Test
    fun showsTheSizeTheCountsWillUse() {
        rule.setContent { WalkThroughContent("", WalkSheet(listOf(WalkSheet.Room("Den", "", "a"))), {}, { _, _ -> }, {}, {}, {}) }
        rule.onNodeWithTag("walk_heard", useUnmergedTree = true).assertTextContains("Type the size like 12x14", substring = true)
        rule.onNodeWithTag("walk_notes").performScrollTo().performTextInput("12x14, 9 ft ceilings, paint")
        rule.onNodeWithTag("walk_heard", useUnmergedTree = true).assertTextContains("Counts use 12 x 14 ft, 9 ft walls, 1 door, 1 window: paint walls and ceiling.")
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
        rule.setContent { WalkThroughContent("", sheet, {}, { _, _ -> }, {}, {}, {}, photos = photos) }
        rule.onNodeWithTag("walk_photo_1").performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("walk_photo_2").assertDoesNotExist()
        rule.onNodeWithText("1 picture").performScrollTo().assertIsDisplayed()
        rule.onNodeWithTag("walk_sort_photos").performScrollTo().performClick()
        rule.onNodeWithTag("walk_loose_4").assertDoesNotExist()
        rule.onNodeWithTag("walk_loose_3").performClick()
        rule.onNodeWithTag("walk_sort_done").performClick()
        assertEquals(listOf(listOf(3L) to "Kitchen"), filed)
    }
}
