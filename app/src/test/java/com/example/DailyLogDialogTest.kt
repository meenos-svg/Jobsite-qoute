package com.example

import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.example.domain.DailyLog
import com.example.domain.DailyLog.Question
import com.example.domain.MaterialUse
import com.example.domain.WeeklyLog
import com.example.ui.DailyLogContent
import com.example.ui.WeeklyLogContent
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w400dp-h860dp-xhdpi")
class DailyLogDialogTest {
    @get:Rule
    val compose = createComposeRule()

    private val day = "2026-12-29"
    private val saved = mutableStateMapOf<DailyLog.Key, String>()
    private var flagged = ""
    private var sent: Boolean? = null
    private val job = DailyLog.Job(
        id = 1, title = "Back deck", address = "7 Sample Rd", crew = listOf(DailyLog.CrewLine("Mike", 7.5, false)), crewNotes = listOf("Mike: Framing — set the posts"),
        receipts = emptyList(), photos = emptyList(), notes = emptyList(), checklistDone = emptyList(), changeOrders = emptyList(), canFlagExtra = true, hoursSoFar = 15.0, quotedHours = 40.0,
        quote = listOf(MaterialUse.QuoteItem("6x6x10 post", "each", 8.0), MaterialUse.QuoteItem("Concrete 80 lb", "bag", 24.0)), addedByHand = false
    )

    @Test
    fun theWeekWaitsForItsUnfinishedDays() {
        var opened = ""
        compose.setContent {
            WeeklyLogContent(
                days = WeeklyLog.days(day), isThisWeek = true, week = mapOf(day to listOf(job)), saved = saved.toMap(),
                onWeek = {}, onOpenDay = { opened = it }, onShowDaily = {}, onSend = { sent = false }, onClose = {}
            )
        }
        compose.onNodeWithTag("weekly_log_send").assertIsNotEnabled()
        compose.onNodeWithText("Finish Tue: 7 questions").performClick()
        assertEquals(day, opened)
        compose.runOnIdle { job.questions.forEach { saved[DailyLog.Key(day, 1, it)] = DailyLog.NONE } }
        compose.onNodeWithTag("weekly_log_send").assertIsEnabled().performClick()
        assertEquals(false, sent)
    }

    @Test
    fun answersEveryQuestionThenSends() {
        saved[DailyLog.Key(day, 1, Question.WEATHER)] = DailyLog.LOOKED_UP + "Clear, high 45, low 30"
        compose.setContent {
            DailyLogContent(
                day = day, isToday = true, onShowWeek = {}, onDay = {}, jobs = listOf(job), canAdd = emptyList(), saved = saved.toMap(),
                onSave = { k, t -> if (t.isBlank()) saved.remove(k) else saved[k] = t }, listen = {}, onScan = {}, scanStatus = "",
                otherDayReceipts = { emptyList() }, onFlagExtra = { _, text -> flagged = text }, onSend = { sent = it }, photoCount = 0, onClose = {}
            )
        }
        fun question(q: Question) = compose.onNodeWithTag("daily_log_question").assertTextEquals(q.ask)
        compose.onNodeWithTag("daily_log_send").assertIsNotEnabled()
        // The weather was looked up, so it starts at the work
        compose.onNodeWithText("Answer 6 questions").performClick()
        question(Question.WORK)
        compose.onNodeWithTag("daily_log_next").assertIsNotEnabled()
        compose.onNodeWithText("Nothing to add").performClick()
        question(Question.MATERIALS)
        compose.onNodeWithText("6x6x10 post").performScrollTo().performClick()
        compose.onNodeWithTag("daily_log_text").performTextInput("4")
        compose.onNodeWithText("6x6x10 post: 4 of 8 each used so far").assertExists()
        compose.onNodeWithTag("daily_log_next").performClick()
        question(Question.DELIVERED)
        compose.onNodeWithTag("daily_log_scan").assertExists()
        compose.onNodeWithTag("daily_log_none").performClick()
        question(Question.EXTRA)
        compose.onNodeWithTag("daily_log_text").performTextInput("Add a gate")
        compose.onNodeWithTag("daily_log_flag").performClick()
        assertEquals("Add a gate", flagged)
        question(Question.PROBLEMS)
        compose.onNodeWithTag("daily_log_none").performClick()
        question(Question.VISITORS)
        compose.onNodeWithTag("daily_log_text").performTextInput("Footer inspection passed")
        compose.onNodeWithTag("daily_log_next").performClick()
        compose.onNodeWithTag("daily_log_send").assertIsEnabled().performClick()
        assertEquals(false, sent)
        assertEquals("6x6x10 post: 4", saved[DailyLog.Key(day, 1, Question.MATERIALS)])
        // Taking an answer back locks it again
        compose.runOnIdle { saved.remove(DailyLog.Key(day, 1, Question.PROBLEMS)) }
        compose.onNodeWithTag("daily_log_send").assertIsNotEnabled()
    }
}
