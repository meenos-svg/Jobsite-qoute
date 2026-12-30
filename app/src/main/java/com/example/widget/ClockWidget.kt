package com.example.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.util.Log
import android.view.View
import android.widget.RemoteViews
import com.example.MainActivity
import com.example.R
import com.example.data.EstimateEntity
import com.example.data.EstimateStatus
import com.example.data.JobSiteDatabase
import com.example.data.JobSiteRepository
import com.example.data.LaborEntryEntity
import com.example.data.PhoneClock
import com.example.data.PunchSender
import com.example.data.SettingsStore
import com.example.domain.WorkerHours
import com.example.ui.laborTaskOf
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.launch

/** What the widget says. */
internal sealed interface ClockWidgetState {
    data object SignedOut : ClockWidgetState
    data class OnTheClock(val entry: LaborEntryEntity, val job: String) : ClockWidgetState
    data class AtLunch(val from: LaborEntryEntity, val leftAt: Long, val job: String) : ClockWidgetState
    /** [jobId] is the last job they clocked into, or null when there isn't one that's still open. */
    data class Off(val jobId: Long?, val job: String) : ClockWidgetState

    companion object {
        suspend fun of(repository: JobSiteRepository, uid: String?, now: Long): ClockWidgetState {
            if (uid == null) return SignedOut
            suspend fun titleOf(id: Long) = repository.getEstimateById(id)?.title() ?: "Job"
            val mine = repository.getAllLaborEntriesSnapshot().filter { it.workerUid == uid }
            mine.filter { it.isRunning }.maxByOrNull { it.startedAt }?.let { return OnTheClock(it, titleOf(it.estimateId)) }
            WorkerHours.atLunch(mine, uid, repository.lunchBreak.entryId.value, now)
                ?.let { return AtLunch(it, it.endedAt ?: now, titleOf(it.estimateId)) }
            val last = mine.maxByOrNull { it.startedAt }?.let { repository.getEstimateById(it.estimateId) }?.takeIf { it.isOpenToClock() }
            return Off(last?.id, last?.title().orEmpty())
        }

        private fun EstimateEntity.title() = projectTitle.ifBlank { jobAddress.ifBlank { "Job" } }

        /** The same jobs the app's own clock offers. */
        private fun EstimateEntity.isOpenToClock() =
            !isArchived && estimateStatus() != EstimateStatus.COMPLETED && estimateStatus() != EstimateStatus.DENIED
    }
}

/**
 * The time clock on the home screen. Its buttons punch without opening the app: the punch is saved on the phone here and
 * [PunchSender] gets it to the office.
 */
class ClockWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = inBackground { refresh(context) }

    override fun onReceive(context: Context, intent: Intent) {
        val tap = Tap.entries.firstOrNull { it.action == intent.action }
        if (tap == null) super.onReceive(context, intent)
        else inBackground {
            tapped(context, tap, intent.getLongExtra(EXTRA_ID, 0L))
            refresh(context)
        }
    }

    private fun inBackground(work: suspend () -> Unit) {
        // Null when it's called straight from a test
        val pending: PendingResult? = goAsync()
        scope.launch {
            try { work() } catch (e: Exception) { Log.e(TAG, "Clock widget", e) } finally { pending?.finish() }
        }
    }

    private suspend fun tapped(context: Context, tap: Tap, id: Long) {
        val uid = signedInUid(context) ?: return
        // The buttons change under the finger, so the second half of a double tap would land on a different one
        val at = SystemClock.elapsedRealtime()
        synchronized(scope) {
            if (lastTapAt != 0L && at - lastTapAt < DOUBLE_TAP_MS) return
            lastTapAt = at
        }
        if (punch(repository(context), tap, id, uid, System.currentTimeMillis())) PunchSender.sendWaiting(context)
    }

    /** Which screen of the app to open. */
    enum class Open { CLOCK, PICK_JOB }

    internal enum class Tap(val action: String) {
        CLOCK_IN("com.example.widget.CLOCK_IN"), LUNCH("com.example.widget.LUNCH"),
        BACK("com.example.widget.BACK_FROM_LUNCH"), CLOCK_OUT("com.example.widget.CLOCK_OUT")
    }

    companion object {
        private const val TAG = "ClockWidget"
        private const val EXTRA_ID = "id"
        private const val EXTRA_OPEN = "open_clock"
        private const val DOUBLE_TAP_MS = 1_500L
        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private var lastTapAt = 0L
        private var watching = false

        /** What a tap on the widget asked the app to open; the app clears it once it has. */
        val asked = MutableStateFlow<Open?>(null)

        /** The app was opened with [intent], maybe from the widget. */
        fun opened(intent: Intent?) {
            // Coming back from the recent apps list hands over the same intent again
            if (intent == null || intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0) return
            val open = intent.getStringExtra(EXTRA_OPEN) ?: return
            asked.value = Open.entries.firstOrNull { it.name == open }
        }

        private fun repository(context: Context) =
            JobSiteRepository(context.applicationContext, JobSiteDatabase.getInstance(context), SettingsStore(context.applicationContext))

        /** Null when signed out, or when what's saved on the phone is still somebody else's. */
        private suspend fun signedInUid(context: Context): String? {
            val uid = runCatching { FirebaseAuth.getInstance().currentUser?.uid }.getOrNull() ?: return null
            return uid.takeIf { SettingsStore(context.applicationContext).getLastSignedInUid() == it }
        }

        private fun signedInName(): String = runCatching { FirebaseAuth.getInstance().currentUser }.getOrNull()
            ?.let { u -> u.displayName?.trim().orEmpty().ifBlank { u.email.orEmpty().substringBefore("@").trim() } }.orEmpty()

        /**
         * [id] is what the widget was showing: the punch to stop or come back from, or the job to clock into. When that's no
         * longer how things are, nothing happens. True when something was punched.
         */
        internal suspend fun punch(repository: JobSiteRepository, tap: Tap, id: Long, uid: String, now: Long): Boolean {
            val clock = PhoneClock(repository)
            suspend fun clockIn(jobId: Long, task: String): List<LaborEntryEntity> {
                val job = repository.getEstimateById(jobId) ?: return emptyList()
                val name = repository.getAllLaborEntriesSnapshot().firstOrNull { it.workerUid == uid && it.workerName.isNotBlank() }?.workerName
                    ?: signedInName().ifBlank { "Team Member" }
                return clock.clockIn(jobId, uid, name, task, job.projectTitle.ifBlank { job.jobAddress }, now, onlyIfOff = true)
            }
            val changed = when (tap) {
                Tap.CLOCK_IN -> clockIn(id, "")
                Tap.BACK -> repository.getLaborEntry(id)?.let { clockIn(it.estimateId, laborTaskOf(it)) }.orEmpty()
                Tap.LUNCH -> clock.startLunch(uid, now, onlyEntry = id)
                Tap.CLOCK_OUT -> clock.clockOut(uid, onlyEntry = id) { it.clockedOutAt(now) }
            }
            changed.forEach { repository.unsentWidgetPunches.add(it.id) }
            return changed.isNotEmpty()
        }

        /** While the app is running, keeps the widget the same as the app: punches, job names, signing in and out. */
        @OptIn(FlowPreview::class)
        fun watch(context: Context) {
            if (watching) return
            watching = true
            val app = context.applicationContext
            val repository = repository(app)
            val signIns = MutableStateFlow("")
            runCatching { FirebaseAuth.getInstance().addAuthStateListener { signIns.value = it.currentUser?.uid.orEmpty() } }
            scope.launch {
                combine(repository.observeLaborEntries(), repository.everyEstimate, repository.lunchBreak.entryId, signIns) { _, _, _, _ -> }
                    .debounce(300L)
                    .collect { runCatching { refresh(app) }.onFailure { Log.w(TAG, "Widget not updated", it) } }
            }
        }

        private fun ids(context: Context): IntArray =
            AppWidgetManager.getInstance(context)?.getAppWidgetIds(ComponentName(context, ClockWidget::class.java)) ?: IntArray(0)

        private suspend fun refresh(context: Context) {
            val ids = ids(context)
            if (ids.isEmpty()) return
            val now = System.currentTimeMillis()
            val state = ClockWidgetState.of(repository(context), signedInUid(context), now)
            AppWidgetManager.getInstance(context).updateAppWidget(ids, views(context, state, now))
        }

        /** Whether the phone can put the widget on the home screen for them, and they don't have it yet. */
        fun canAdd(context: Context): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && ids(context).isEmpty() &&
            AppWidgetManager.getInstance(context)?.isRequestPinAppWidgetSupported == true

        /** Android asks them where it goes. */
        fun add(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                AppWidgetManager.getInstance(context).requestPinAppWidget(ComponentName(context, ClockWidget::class.java), null, null)
            }
        }

        private fun opens(context: Context, open: Open?): PendingIntent {
            val intent = Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .apply { open?.let { putExtra(EXTRA_OPEN, it.name) } }
            return PendingIntent.getActivity(
                context, 7100 + (open?.ordinal ?: 9), intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        private fun punches(context: Context, tap: Tap, id: Long): PendingIntent = PendingIntent.getBroadcast(
            context, 0, Intent(context, ClockWidget::class.java).setAction(tap.action).putExtra(EXTRA_ID, id),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        internal fun views(context: Context, state: ClockWidgetState, now: Long): RemoteViews {
            val v = RemoteViews(context.packageName, R.layout.clock_widget)
            fun show(title: String, detail: String, open: Open?, since: Long? = null) {
                v.setTextViewText(R.id.clock_widget_title, title)
                v.setTextViewText(R.id.clock_widget_detail, detail)
                v.setOnClickPendingIntent(R.id.clock_widget_root, opens(context, open))
                v.setViewVisibility(R.id.clock_widget_timer, if (since == null) View.GONE else View.VISIBLE)
                // Counts on its own from here, so the widget doesn't have to be redrawn every minute
                if (since != null) v.setChronometer(R.id.clock_widget_timer, SystemClock.elapsedRealtime() - (now - since).coerceAtLeast(0L), null, true)
                else v.setChronometer(R.id.clock_widget_timer, SystemClock.elapsedRealtime(), null, false)
            }
            fun button(id: Int, text: String?, look: Int, color: Int, onTap: PendingIntent?) {
                v.setViewVisibility(id, if (text == null) View.GONE else View.VISIBLE)
                if (text == null) return
                v.setTextViewText(id, text)
                v.setInt(id, "setBackgroundResource", look)
                v.setTextColor(id, context.getColor(color))
                v.setOnClickPendingIntent(id, onTap)
            }
            fun first(text: String, onTap: PendingIntent) =
                button(R.id.clock_widget_first, text, R.drawable.clock_widget_main_button, R.color.clock_widget_on_main, onTap)
            fun second(text: String?, onTap: PendingIntent? = null, stop: Boolean = false) = button(
                R.id.clock_widget_second, text, if (stop) R.drawable.clock_widget_stop_button else R.drawable.clock_widget_plain_button,
                if (stop) R.color.white else R.color.clock_widget_on_plain, onTap
            )
            when (state) {
                ClockWidgetState.SignedOut -> {
                    show("Time clock", "Open the app and sign in first", null)
                    first("Open JobSite", opens(context, null))
                    second(null)
                }
                is ClockWidgetState.OnTheClock -> {
                    show("On the clock", state.job, Open.CLOCK, state.entry.startedAt)
                    first("Start lunch", punches(context, Tap.LUNCH, state.entry.id))
                    second("Clock out", punches(context, Tap.CLOCK_OUT, state.entry.id), stop = true)
                }
                is ClockWidgetState.AtLunch -> {
                    show("At lunch", "Back to ${state.job}", Open.CLOCK, state.leftAt)
                    first("Back from lunch", punches(context, Tap.BACK, state.from.id))
                    second("Other job", opens(context, Open.PICK_JOB))
                }
                is ClockWidgetState.Off -> if (state.jobId == null) {
                    show("Off the clock", "Pick a job to clock in", Open.PICK_JOB)
                    first("Pick a job", opens(context, Open.PICK_JOB))
                    second(null)
                } else {
                    show("Off the clock", "Last job: ${state.job}", Open.PICK_JOB)
                    first("Clock in", punches(context, Tap.CLOCK_IN, state.jobId))
                    second("Other job", opens(context, Open.PICK_JOB))
                }
            }
            return v
        }
    }
}
