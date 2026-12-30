package com.example.data

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Clocking in, out and to lunch for whoever's phone this is, shared by the app and the home screen widget. Everything is
 * saved on the phone before it returns the punches that changed; sending those to the office is up to the caller, so no
 * signal can't stop a punch halfway.
 */
class PhoneClock(private val repository: JobSiteRepository) {

    /** Stops every running clock [uid] has. [onlyEntry]: does nothing unless that's the punch still running. */
    suspend fun clockOut(uid: String, onlyEntry: Long? = null, stop: (LaborEntryEntity) -> LaborEntryEntity): List<LaborEntryEntity> =
        oneAtATime.withLock { stopRunning(uid, onlyEntry, stop) }

    /** Coming back is a new punch, so the time between is never counted. */
    suspend fun startLunch(uid: String, now: Long, onlyEntry: Long? = null): List<LaborEntryEntity> = oneAtATime.withLock {
        val running = repository.getRunningLaborEntries(uid)
        if (running.isEmpty() || (onlyEntry != null && running.none { it.id == onlyEntry })) return@withLock emptyList()
        // Written down first, so the lunch screen is there the moment the clock stops
        repository.lunchBreak.start(running.maxBy { it.startedAt }.id)
        stopRunning(uid, onlyEntry) { it.clockedOutAt(now) }
    }

    /** Starts the clock on [estimateId], stopping any other first. [onlyIfOff]: does nothing when a clock is already running. */
    suspend fun clockIn(
        estimateId: Long, uid: String, workerName: String, task: String, jobTitle: String, now: Long, onlyIfOff: Boolean = false
    ): List<LaborEntryEntity> = oneAtATime.withLock {
        if (onlyIfOff && repository.getRunningLaborEntries(uid).isNotEmpty()) return@withLock emptyList()
        val stopped = stopRunning(uid, null) { it.clockedOutAt(now) }
        repository.lunchBreak.end()
        val entry = LaborEntryEntity(
            estimateId = estimateId, workerUid = uid, workerName = workerName, startedAt = now, note = task.trim().take(200), updatedAt = now
        )
        repository.upsertLaborEntry(entry)
        repository.scheduleClockReminder(entry, jobTitle)
        stopped + entry
    }

    private suspend fun stopRunning(uid: String, onlyEntry: Long?, stop: (LaborEntryEntity) -> LaborEntryEntity): List<LaborEntryEntity> {
        val running = repository.getRunningLaborEntries(uid)
        if (onlyEntry != null && running.none { it.id == onlyEntry }) return emptyList()
        return running.map(stop).onEach {
            repository.upsertLaborEntry(it)
            repository.cancelClockReminder(it.id)
        }
    }

    private companion object {
        /** The app and the widget can be tapped at the same moment. */
        val oneAtATime = Mutex()
    }
}
