package com.example

import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.EstimateEntity
import com.example.data.EstimateStatus
import com.example.data.JobSiteDatabase
import com.example.data.JobSiteRepository
import com.example.data.LaborEntryEntity
import com.example.data.LunchBreak
import com.example.data.PunchSender
import com.example.data.SettingsStore
import com.example.widget.ClockWidget
import com.example.widget.ClockWidget.Tap
import com.example.widget.ClockWidgetState
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.util.Calendar

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ClockWidgetTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val db = Room.inMemoryDatabaseBuilder(context, JobSiteDatabase::class.java).allowMainThreadQueries().build()
    private val repo = JobSiteRepository(context, db, SettingsStore(context))
    private val me = "me"
    /** Noon, so lunch never crosses midnight. */
    private val noon = Calendar.getInstance().apply { set(Calendar.HOUR_OF_DAY, 12); set(Calendar.MINUTE, 0) }.timeInMillis
    private val hour = 3_600_000L

    @Before
    fun job() = runBlocking<Unit> {
        db.estimateDao().insertEstimate(EstimateEntity(id = 1, projectTitle = "Back deck", status = EstimateStatus.WON_IN_PROGRESS.wireValue))
    }

    @After
    fun close() = db.close()

    private suspend fun state(at: Long) = ClockWidgetState.of(repo, me, at)
    private suspend fun worked(uid: String = me, end: Long? = noon - hour) =
        LaborEntryEntity(estimateId = 1, workerUid = uid, workerName = "Phillip", startedAt = noon - 2 * hour, endedAt = end, note = "Framing").also { repo.upsertLaborEntry(it) }

    private fun shown(state: ClockWidgetState): View = ClockWidget.views(context, state, noon).apply(context, FrameLayout(context))
    private fun View.text(id: Int) = findViewById<TextView>(id).takeIf { it.visibility == View.VISIBLE }?.text?.toString()

    @Test
    fun aWholeDayOnTheWidget() = runBlocking {
        worked()
        assertEquals(ClockWidgetState.Off(1, "Back deck"), state(noon))

        assertTrue(ClockWidget.punch(repo, Tap.CLOCK_IN, 1, me, noon))
        val on = state(noon) as ClockWidgetState.OnTheClock
        assertEquals("Phillip", on.entry.workerName)
        repo.upsertLaborEntry(on.entry.copy(note = "Framing — ledger"))

        assertTrue(ClockWidget.punch(repo, Tap.LUNCH, on.entry.id, me, noon + hour))
        val lunch = state(noon + hour) as ClockWidgetState.AtLunch
        assertEquals(noon + hour, lunch.leftAt)

        assertTrue(ClockWidget.punch(repo, Tap.BACK, lunch.from.id, me, noon + 2 * hour))
        val back = state(noon + 2 * hour) as ClockWidgetState.OnTheClock
        assertEquals("Framing", back.entry.note)

        assertTrue(ClockWidget.punch(repo, Tap.CLOCK_OUT, back.entry.id, me, noon + 3 * hour))
        assertEquals(ClockWidgetState.Off(1, "Back deck"), state(noon + 3 * hour))
        assertEquals(setOf(on.entry.id, back.entry.id), repo.unsentWidgetPunches.ids())
        assertEquals(3.0, repo.getAllLaborEntriesSnapshot().sumOf { it.hours(noon) }, 0.001)
    }

    @Test
    fun aWidgetThatIsBehindDoesNothing() = runBlocking {
        val running = worked(end = null)
        // Already on the clock, so Clock in can't start a second one
        assertFalse(ClockWidget.punch(repo, Tap.CLOCK_IN, 1, me, noon))
        // Showing a punch that ended a while ago
        assertFalse(ClockWidget.punch(repo, Tap.CLOCK_OUT, running.id + 1, me, noon))
        assertFalse(ClockWidget.punch(repo, Tap.LUNCH, running.id + 1, me, noon))
        assertEquals(0L, LunchBreak(context).entryId.value)
        assertEquals(listOf(running), repo.getAllLaborEntriesSnapshot())
        assertTrue(repo.unsentWidgetPunches.ids().isEmpty())
    }

    @Test
    fun onlyMyOwnClockAndOnlyOpenJobs() = runBlocking {
        worked(uid = "mike", end = null)
        assertEquals(ClockWidgetState.Off(null, ""), state(noon))
        worked()
        db.estimateDao().updateEstimate(repo.getEstimateById(1)!!.copy(status = EstimateStatus.COMPLETED.wireValue))
        assertEquals(ClockWidgetState.Off(null, ""), state(noon))
        assertEquals(ClockWidgetState.SignedOut, ClockWidgetState.of(repo, null, noon))
    }

    @Test
    fun aPunchStaysOnTheListUntilTheOfficeHasTheLatestOne() = runBlocking {
        val entry = worked(end = null)
        repo.unsentWidgetPunches.add(entry.id)
        assertFalse(PunchSender.sendAll(repo) { false })
        // Clocked out while the clock-in was still going out
        assertFalse(PunchSender.sendAll(repo) { repo.upsertLaborEntry(it.clockedOutAt(noon)); true })
        assertTrue(PunchSender.sendAll(repo) { it.endedAt == noon })
    }

    @Test
    fun theOpenAppSeesLunchStartedOnTheWidget() {
        val app = LunchBreak(context)
        LunchBreak(context).start(5)
        shadowOf(android.os.Looper.getMainLooper()).idle()
        assertEquals(5L, app.entryId.value)
    }

    @Test
    fun theButtonsFitWhatTheyreDoing() {
        val entry = LaborEntryEntity(estimateId = 1, workerUid = me, workerName = "Phillip", startedAt = noon - hour)
        fun check(state: ClockWidgetState, title: String, detail: String, first: String, second: String?, timer: Boolean) {
            val v = shown(state)
            assertEquals(title, v.text(R.id.clock_widget_title))
            assertEquals(detail, v.text(R.id.clock_widget_detail))
            assertEquals(first, v.text(R.id.clock_widget_first))
            assertEquals(second, v.text(R.id.clock_widget_second))
            assertEquals(timer, v.text(R.id.clock_widget_timer) != null)
        }
        check(ClockWidgetState.OnTheClock(entry, "Back deck"), "On the clock", "Back deck", "Start lunch", "Clock out", true)
        check(ClockWidgetState.AtLunch(entry, noon, "Back deck"), "At lunch", "Back to Back deck", "Back from lunch", "Other job", true)
        check(ClockWidgetState.Off(1, "Back deck"), "Off the clock", "Last job: Back deck", "Clock in", "Other job", false)
        check(ClockWidgetState.Off(null, ""), "Off the clock", "Pick a job to clock in", "Pick a job", null, false)
        check(ClockWidgetState.SignedOut, "Time clock", "Open the app and sign in first", "Open JobSite", null, false)
    }

    @Test
    fun comingBackFromRecentAppsDoesNotOpenTheClockAgain() {
        val fromWidget = Intent().putExtra("open_clock", ClockWidget.Open.PICK_JOB.name)
        ClockWidget.opened(Intent(fromWidget).addFlags(Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY))
        assertNull(ClockWidget.asked.value)
        ClockWidget.opened(fromWidget)
        assertEquals(ClockWidget.Open.PICK_JOB, ClockWidget.asked.value)
        ClockWidget.asked.value = null
    }
}
