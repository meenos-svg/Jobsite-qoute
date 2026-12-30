package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.example.data.CloudClockPunch
import com.example.data.EstimateEntity
import com.example.data.LaborEntryEntity
import com.example.data.ProjectPhotoEntity
import com.example.domain.WorkerHours
import com.example.ui.HoursWorker
import com.example.ui.PunchEditDialog
import com.example.ui.WorkerHoursDialog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WorkerHoursDialogTest {
    @get:Rule
    val compose = createComposeRule()

    private val start = System.currentTimeMillis() - 2 * 3_600_000L
    private val entries = listOf(
        LaborEntryEntity(id = 5, estimateId = 1, workerUid = "a", workerName = "Mike", startedAt = start, endedAt = start + 3_600_000L),
        LaborEntryEntity(id = 6, estimateId = 1, workerUid = "b", workerName = "Ann", startedAt = start, endedAt = start + 3_600_000L)
    )
    private val punches = listOf(CloudClockPunch(laborLocalId = 5, estimateLocalId = 1, kind = "in", atMs = start, gps = "ok", lat = 39.6, lng = -79.9, address = "900 Mall Rd", jobMiles = 3.2, reason = "Dump run"))
    private var added: List<Any>? = null
    private var tapped: LaborEntryEntity? = null

    private fun show(isAdmin: Boolean, shown: List<LaborEntryEntity> = entries) = compose.setContent {
        WorkerHoursDialog(
            entries = shown, estimates = listOf(EstimateEntity(id = 1, projectTitle = "Back deck")), team = listOf(HoursWorker("a", "Mike")),
            myUid = "a", isAdmin = isAdmin, onAddHours = { job, uid, name, _, hours, _ -> added = listOf(job, uid, name, hours); null },
            onEditPunch = { tapped = it }, clockPunches = if (isAdmin) punches else emptyList(), quotedHours = mapOf(1L to 1.5), isOnline = true, onNotify = {}, onDismiss = {}
        )
    }

    @Test
    fun officeSeesWarningsAndAddsHoursForSomeoneWithNoAccount() {
        show(isAdmin = true)
        compose.onNodeWithTag("hours_by_week").performClick()
        // Two hours ago can be last week when this runs early on a Sunday
        if (WorkerHours.weekStart(start) == WorkerHours.weekStart(System.currentTimeMillis())) {
            compose.onNodeWithText("3.2 mi from the job. They said: Dump run").performScrollTo().assertExists()
            compose.onNodeWithText("over the 1.50 quoted", substring = true).performScrollTo().assertExists()
        }
        compose.onNodeWithTag("add_worker_hours").performScrollTo().performClick()
        compose.onNodeWithTag("save_worker_hours").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithTag("worker_hours_name").performScrollTo().performTextInput("Old Joe")
        compose.onNodeWithTag("worker_hours_amount").performScrollTo().performTextInput("6.5")
        compose.onNodeWithText("Back deck").performScrollTo().performClick()
        compose.onNodeWithTag("save_worker_hours").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(listOf<Any>(1L, "name:old joe", "Old Joe", 6.5), added) }
        compose.onNodeWithTag("worker_hours_dialog").assertExists()
    }

    @Test
    fun hoursCanGoOnTheOffice() {
        show(isAdmin = true)
        compose.onNodeWithTag("add_worker_hours").performScrollTo().performClick()
        compose.onNodeWithTag("worker_hours_name").performScrollTo().performTextInput("Old Joe")
        compose.onNodeWithTag("worker_hours_amount").performScrollTo().performTextInput("0:30")
        compose.onNodeWithTag("worker_hours_office").performScrollTo().performClick()
        compose.onNodeWithTag("save_worker_hours").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(listOf<Any>(EstimateEntity.OFFICE_ID, "name:old joe", "Old Joe", 0.5), added) }
    }

    @Test
    fun aNameOpensEverythingThatPersonDid() {
        val now = System.currentTimeMillis()
        val mike = LaborEntryEntity(id = 7, estimateId = 1, workerUid = "a", workerName = "Mike", startedAt = now - 60_000L, note = "Framing")
        compose.setContent {
            WorkerHoursDialog(
                entries = listOf(mike, mike.copy(id = 8, workerUid = "b", workerName = "Ann")), estimates = listOf(EstimateEntity(id = 1, projectTitle = "Back deck")),
                team = listOf(HoursWorker("a", "Mike")), myUid = "z", isAdmin = true, onAddHours = { _, uid, _, _, _, _ -> added = listOf(uid); null },
                onEditPunch = { tapped = it }, clockPunches = emptyList(), quotedHours = emptyMap(), isOnline = true, onNotify = {}, onDismiss = {},
                photos = listOf(ProjectPhotoEntity(id = 3, estimateId = 1, filePath = "", uploadedByUid = "a", takenAt = now), ProjectPhotoEntity(id = 4, estimateId = 1, filePath = "", uploadedByUid = "b", takenAt = now))
            )
        }
        compose.onNodeWithTag("day_person_a").performScrollTo().performClick()
        compose.onNodeWithText("Framing").assertExists()
        compose.onNodeWithTag("person_photo_3").assertExists()
        compose.onNodeWithTag("person_photo_4").assertDoesNotExist()
        compose.onNodeWithTag("person_punch_8").assertDoesNotExist()
        compose.onNodeWithTag("person_punch_7").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(7L, tapped?.id) }
        compose.onNodeWithTag("add_worker_hours").performScrollTo().performClick()
        compose.onNodeWithTag("worker_hours_amount").performScrollTo().performTextInput(":01")
        compose.onNodeWithTag("worker_hours_office").performScrollTo().performClick()
        compose.onNodeWithTag("save_worker_hours").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(listOf<Any>("a"), added) }
        compose.onNodeWithTag("person_back").performClick()
        compose.onNodeWithTag("day_person_b").assertExists()
    }

    @Test
    fun aPersonsNameStaysAtTheTopWhileTheirTimesScroll() {
        val now = System.currentTimeMillis()
        val many = (1L..30L).map { LaborEntryEntity(id = it, estimateId = 1, workerUid = "a", workerName = "Mike", startedAt = now - it * 1000L, endedAt = now, note = "Framing") }
        show(isAdmin = true, many)
        compose.onNodeWithTag("day_person_a").performScrollTo().performClick()
        compose.onNodeWithTag("person_punch_1").performScrollTo()
        compose.onNodeWithTag("person_punch_30").performScrollTo()
        compose.onNodeWithTag("person_name").assertIsDisplayed()
        compose.onNodeWithTag("person_back").assertIsDisplayed()
        compose.onNodeWithText("Close").assertIsDisplayed()
    }

    @Test
    fun dayOpensOnWhoIsOnTheClockAndATapFixesIt() {
        val now = System.currentTimeMillis()
        show(isAdmin = true, listOf(LaborEntryEntity(id = 7, estimateId = 1, workerUid = "a", workerName = "Mike", startedAt = now - 60_000L)))
        compose.onNodeWithText("1 on the clock now").assertExists()
        compose.onNodeWithText("Back deck").performScrollTo().assertExists()
        compose.onNodeWithTag("day_punch_7").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(7L, tapped?.id) }
    }

    @Test
    fun officeCanClockOutSomebodyWhoForgot() {
        val began = System.currentTimeMillis() - 3 * 3_600_000L
        var saved: Pair<Long, Long?>? = null
        compose.setContent {
            PunchEditDialog(
                entry = LaborEntryEntity(id = 8, estimateId = 1, workerUid = "a", workerName = "Mike", startedAt = began), jobTitle = "Back deck",
                onSave = { start, end, _, _, _ -> saved = start to end }, onDelete = null, onDismiss = {}
            )
        }
        compose.onNodeWithText("Save").performClick()
        compose.runOnIdle { assertEquals(null, saved!!.second) }
        compose.onNodeWithTag("punch_clock_out").performScrollTo().performClick()
        compose.onNodeWithText("Save").performClick()
        compose.runOnIdle { assertTrue((saved!!.second ?: 0L) > began) }
    }

    @Test
    fun officeTimeCanBeMadeYardTime() {
        var job = 0L
        val now = System.currentTimeMillis()
        compose.setContent {
            PunchEditDialog(
                entry = LaborEntryEntity(id = 8, estimateId = EstimateEntity.OFFICE_ID, workerUid = "a", workerName = "Mike", startedAt = now - 3_600_000L, endedAt = now - 60_000L), jobTitle = "Office",
                onSave = { _, _, _, _, id -> job = id }, onDelete = null, onDismiss = {}
            )
        }
        compose.onNodeWithTag("punch_place_${EstimateEntity.YARD_ID}").performClick()
        compose.onNodeWithText("Save").performClick()
        compose.runOnIdle { assertEquals(EstimateEntity.YARD_ID, job) }
    }

    @Test
    fun crewSeeOnlyTheirOwn() {
        show(isAdmin = false)
        compose.onNodeWithText("My hours").assertExists()
        compose.onNodeWithText("Ann").assertDoesNotExist()
        compose.onNodeWithTag("add_worker_hours").assertDoesNotExist()
        compose.onNodeWithTag("hours_by_week").performClick()
        compose.onNodeWithText("Ann").assertDoesNotExist()
        compose.onNodeWithText("By job, against the quote").assertDoesNotExist()
    }
}
