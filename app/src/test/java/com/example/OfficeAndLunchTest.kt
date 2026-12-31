package com.example

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.EstimateEntity
import com.example.data.JobSiteDatabase
import com.example.data.JobSiteRepository
import com.example.data.LaborEntryEntity
import com.example.data.LunchBreak
import com.example.data.SettingsStore
import com.example.ui.ClockJobOption
import com.example.ui.ClockTarget
import com.example.ui.ClockTargetPickerDialog
import com.example.ui.OffJobTimeDialog
import com.example.ui.TimeClockDialog
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class OfficeAndLunchTest {
    @get:Rule
    val compose = createComposeRule()

    private val context: Context = ApplicationProvider.getApplicationContext()
    private val now = System.currentTimeMillis()

    @Test
    fun officeHoursSaveButTheOfficeIsNeverInTheJobLists() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(context, JobSiteDatabase::class.java).allowMainThreadQueries().build()
        val repo = JobSiteRepository(context, db, SettingsStore(context))
        val first = LaborEntryEntity(estimateId = EstimateEntity.OFFICE_ID, workerUid = "a", workerName = "Mike", startedAt = now - 60_000L, endedAt = now)
        repo.upsertLaborEntry(first)
        repo.upsertLaborEntry(first.copy(id = first.id + 1))
        repo.upsertLaborEntry(first.copy(id = first.id + 2, estimateId = EstimateEntity.YARD_ID))
        assertEquals(3, repo.getAllLaborEntriesSnapshot().size)
        assertEquals(emptyList<Long>(), repo.allEstimates.first().map { it.id })
        // Cloud sync has to see it: a job missing from its list is deleted for everyone, hours and all
        assertEquals(setOf(EstimateEntity.OFFICE_ID, EstimateEntity.YARD_ID), repo.everyEstimate.first().map { it.id }.toSet())
        db.close()
    }

    @Test
    fun lunchIsRememberedWhenTheAppCloses() {
        LunchBreak(context).start(5)
        assertEquals(5L, LunchBreak(context).entryId.value)
        LunchBreak(context).end()
        assertEquals(0L, LunchBreak(context).entryId.value)
    }

    private val tapped = mutableListOf<String>()

    @Composable
    private fun Clock(entry: LaborEntryEntity, onLunch: Boolean) = TimeClockDialog(
        jobTitle = "Back deck", isNewTmTarget = false, onChangeTarget = { tapped += "pick" }, jobEntries = listOf(entry), myUid = "a",
        myRunning = entry.takeIf { it.isRunning }, myRunningJobTitle = null, taskOptions = listOf("Framing"), estimatedHours = 0.0,
        onClockIn = { tapped += "in" }, onClockOut = { tapped += "out" }, onSetTask = { _, _ -> }, onAddManual = { _, _ -> }, onEditPunch = {},
        onAddPunch = null, onOpenJob = null, onDismiss = {}, onShowHours = {}, seesEveryone = false,
        lunch = entry.takeIf { onLunch }, lunchJobTitle = "Back deck", onStartLunch = { tapped += "lunch" }, onBackFromLunch = { tapped += "back" },
        onAddPictures = { _, _ -> }, pictureCount = 2
    )

    @Test
    fun startLunchShowsOnlyWhileTheClockRuns() {
        val running = LaborEntryEntity(id = 5, estimateId = 1, workerUid = "a", workerName = "Mike", startedAt = now - 60_000L)
        compose.setContent { Clock(running, onLunch = false) }
        compose.onNodeWithTag("clock_back_from_lunch").assertDoesNotExist()
        compose.onNodeWithTag("clock_start_lunch").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(listOf("lunch"), tapped) }
    }

    @Test
    fun picturesCanBeAddedWhileOnTheClockAtAJob() {
        val running = LaborEntryEntity(id = 5, estimateId = 1, workerUid = "a", workerName = "Mike", startedAt = now - 60_000L)
        compose.setContent { Clock(running, onLunch = false) }
        compose.onNodeWithTag("clock_take_photo").performScrollTo().assertExists()
        compose.onNodeWithTag("clock_pick_photos").assertExists()
        compose.onNodeWithText("2 pictures added to this job since you clocked in.").assertExists()
    }

    @Test
    fun noPicturesOnOfficeTimeOrOffTheClock() {
        var entry by mutableStateOf(LaborEntryEntity(id = 5, estimateId = EstimateEntity.OFFICE_ID, workerUid = "a", workerName = "Mike", startedAt = now - 60_000L))
        compose.setContent { Clock(entry, onLunch = false) }
        compose.onNodeWithTag("clock_take_photo").assertDoesNotExist()
        entry = entry.copy(estimateId = 1, endedAt = now)
        compose.onNodeWithTag("clock_take_photo").assertDoesNotExist()
    }

    @Test
    fun aJobCanBeSwitchedWhileTheClockRuns() {
        val running = LaborEntryEntity(id = 5, estimateId = 1, workerUid = "a", workerName = "Mike", startedAt = now - 60_000L)
        compose.setContent { Clock(running, onLunch = false) }
        compose.onNodeWithTag("clock_target").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(listOf("pick"), tapped) }
    }

    @Test
    fun searchFindsAJobByNameOrAddress() {
        var picked: ClockTarget? = null
        compose.setContent {
            ClockTargetPickerDialog(
                jobs = listOf(ClockJobOption(1, "Back deck", "Won • 71 Mechanic St", null, "Ann"), ClockJobOption(2, "Bathroom", "Won • 9 High St", null, "Bo")),
                clients = emptyList(), savedClients = emptyList(), onPick = { picked = it }, onDismiss = {}
            )
        }
        compose.onNodeWithTag("clock_yard").assertExists()
        compose.onNodeWithTag("clock_search").performTextInput("mechanic deck")
        compose.onNodeWithText("Bathroom").assertDoesNotExist()
        compose.onNodeWithText("Back deck").performClick()
        compose.runOnIdle { assertEquals(ClockTarget.Job(1), picked) }
    }

    @Test
    fun officeTimeIsJustTheMinutes() {
        var added: Pair<Int, String>? = null
        compose.setContent { OffJobTimeDialog(EstimateEntity.OFFICE_ID, onAdd = { m, w -> added = m to w }, onDismiss = {}) }
        compose.onNodeWithTag("off_job_add").assertIsNotEnabled()
        compose.onNodeWithTag("off_job_minutes").performTextInput("35")
        compose.onNodeWithText("Add 35 min").performClick()
        compose.runOnIdle { assertEquals(35 to "Meeting", added) }
    }

    @Test
    fun yardTimeCanSayWhatFor() {
        var added: Pair<Int, String>? = null
        compose.setContent { OffJobTimeDialog(EstimateEntity.YARD_ID, onAdd = { m, w -> added = m to w }, onDismiss = {}) }
        compose.onNodeWithText("Add yard time").assertExists()
        compose.onNodeWithTag("off_job_minutes").performTextInput("20")
        compose.onNodeWithTag("off_job_detail").performScrollTo().performTextInput("Block and mortar")
        compose.onNodeWithText("Add 20 min").performClick()
        compose.runOnIdle { assertEquals(20 to "Loading tools — Block and mortar", added) }
    }

    @Test
    fun atLunchOneTapGoesBackToTheSameJob() {
        val ended = LaborEntryEntity(id = 5, estimateId = 1, workerUid = "a", workerName = "Mike", startedAt = now - 60_000L, endedAt = now)
        compose.setContent { Clock(ended, onLunch = true) }
        compose.onNodeWithTag("clock_start_lunch").assertDoesNotExist()
        compose.onNodeWithTag("bubble_clock_in").assertDoesNotExist()
        compose.onNodeWithText("At lunch since", substring = true).assertExists()
        compose.onNodeWithTag("clock_back_from_lunch").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(listOf("back"), tapped) }
    }
}
