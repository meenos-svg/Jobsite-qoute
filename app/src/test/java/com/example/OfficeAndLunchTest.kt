package com.example

import android.content.Context
import androidx.compose.runtime.Composable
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
import com.example.ui.OfficeTimeDialog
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
        assertEquals(2, repo.getAllLaborEntriesSnapshot().size)
        assertEquals(emptyList<Long>(), repo.allEstimates.first().map { it.id })
        // Cloud sync has to see it: a job missing from its list is deleted for everyone, hours and all
        assertEquals(listOf(EstimateEntity.OFFICE_ID), repo.everyEstimate.first().map { it.id })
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
        jobTitle = "Back deck", isNewTmTarget = false, canChangeTarget = onLunch, onChangeTarget = {}, jobEntries = listOf(entry), myUid = "a",
        myRunning = entry.takeIf { it.isRunning }, myRunningJobTitle = null, taskOptions = listOf("Framing"), estimatedHours = 0.0,
        onClockIn = { tapped += "in" }, onClockOut = { tapped += "out" }, onSetTask = { _, _ -> }, onAddManual = { _, _ -> }, onEditPunch = {},
        onAddPunch = null, onOpenJob = null, onDismiss = {}, onShowHours = {}, seesEveryone = false,
        lunch = entry.takeIf { onLunch }, lunchJobTitle = "Back deck", onStartLunch = { tapped += "lunch" }, onBackFromLunch = { tapped += "back" }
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
    fun officeTimeIsJustTheMinutes() {
        var added: Pair<Int, String>? = null
        compose.setContent { OfficeTimeDialog(onAdd = { m, w -> added = m to w }, onDismiss = {}) }
        compose.onNodeWithTag("office_add").assertIsNotEnabled()
        compose.onNodeWithTag("office_minutes").performTextInput("35")
        compose.onNodeWithText("Add 35 min").performClick()
        compose.runOnIdle { assertEquals(35 to "Meeting", added) }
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
