package com.example.data

import android.content.Context
import android.util.Log
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.R
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Sends punches made on the home screen widget to the office. The app may be closed, so nothing else is there to do it.
 * With no signal Android holds this until there is some, even after a restart.
 */
class PunchSender(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val context = applicationContext
        val settings = SettingsStore(context)
        val repository = JobSiteRepository(context, JobSiteDatabase.getInstance(context), settings)
        if (repository.unsentWidgetPunches.ids().isEmpty()) return Result.success()
        configureAppCheck(context, null)
        val uid = FirebaseAuth.getInstance().currentUser?.uid
        val companyId = settings.getLastActiveCompanyId()
        // Signed out, or somebody else signed in: they stay on the list until their owner opens the app
        if (uid == null || companyId.isNullOrBlank() || settings.getLastSignedInUid() != uid) return Result.success()
        val cloud = FirestoreCloudSyncRepository(FirebaseFirestore.getInstance(context.getString(R.string.firestore_database_id)))
        val allSent = sendAll(repository) { entry ->
            // Firestore waits for signal instead of failing
            withTimeoutOrNull(SEND_TIMEOUT_MS) { cloud.upsertLaborEntry(uid, companyId, entry).isSuccess } == true
        }
        return when {
            allSent -> Result.success()
            runAttemptCount < MAX_TRIES -> Result.retry()
            else -> Result.failure() // Opening the app tries again
        }
    }

    companion object {
        private const val WORK_NAME = "send_widget_punches"
        private const val SEND_TIMEOUT_MS = 60_000L
        private const val MAX_TRIES = 10

        /** Starts sending what's waiting, right away when there's signal. */
        fun sendWaiting(context: Context) {
            if (UnsentHours(context, "unsent_widget_punches").ids().isEmpty()) return
            val request = OneTimeWorkRequestBuilder<PunchSender>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build()
            runCatching { WorkManager.getInstance(context).enqueueUniqueWork(WORK_NAME, ExistingWorkPolicy.REPLACE, request) }
                .onFailure { Log.w("PunchSender", "Couldn't start sending: ${it.message}") }
        }

        /** True when nothing is left to send. A punch that changed while it was going out stays on the list to go again. */
        internal suspend fun sendAll(repository: JobSiteRepository, send: suspend (LaborEntryEntity) -> Boolean): Boolean {
            repository.unsentWidgetPunches.ids().sorted().forEach { id ->
                val entry = repository.getLaborEntry(id)
                if (entry == null || (send(entry) && repository.getLaborEntry(id) == entry)) repository.unsentWidgetPunches.remove(id)
            }
            return repository.unsentWidgetPunches.ids().isEmpty()
        }
    }
}
