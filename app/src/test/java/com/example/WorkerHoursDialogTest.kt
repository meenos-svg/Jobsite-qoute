package com.example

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
import com.example.domain.WorkerHours
import com.example.ui.HoursWorker
import com.example.ui.WorkerHoursDialog
import org.junit.Assert.assertEquals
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

    private fun show(isAdmin: Boolean) = compose.setContent {
        WorkerHoursDialog(
            entries = entries, estimates = listOf(EstimateEntity(id = 1, projectTitle = "Back deck")), team = listOf(HoursWorker("a", "Mike")),
            myUid = "a", isAdmin = isAdmin, onAddHours = { job, uid, name, _, hours, _ -> added = listOf(job, uid, name, hours); null },
            onEditPunch = {}, clockPunches = if (isAdmin) punches else emptyList(), quotedHours = mapOf(1L to 1.5), onNotify = {}, onDismiss = {}
        )
    }

    @Test
    fun officeSeesWarningsAndAddsHoursForSomeoneWithNoAccount() {
        show(isAdmin = true)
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
    fun crewSeeOnlyTheirOwn() {
        show(isAdmin = false)
        compose.onNodeWithText("My hours").assertExists()
        compose.onNodeWithText("Ann").assertDoesNotExist()
        compose.onNodeWithTag("add_worker_hours").assertDoesNotExist()
        compose.onNodeWithText("By job, against the quote").assertDoesNotExist()
    }
}
