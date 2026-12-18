package com.example.data

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.BuildConfig
import com.example.MainActivity
import com.example.domain.AppRelease
import com.example.domain.AppUpdate
import java.util.concurrent.TimeUnit

/** What the last check found, shared by the in-app banner and the background check. */
object AppUpdateCache {
    /** SystemClock.elapsedRealtime() of the last answer from GitHub; 0 before the first one. */
    @Volatile var checkedAtMs = 0L
    @Volatile var found: AppRelease? = null
}

/**
 * Once a day, while the app is closed, asks GitHub whether a newer build was released and posts a
 * phone notification ("Update ready") the first time it sees each one. Tapping the notification
 * opens the app, where the update strip at the top does the download and install.
 */
class AppUpdateCheckWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        if (!AppUpdate.canCheck(BuildConfig.RELEASE_BUILD, BuildConfig.BUILD_TIME_MS)) return Result.success()
        // Offline or GitHub didn't answer: WorkManager tries again at the next daily run
        val latest = AppUpdateService.fetchLatestRelease() ?: return Result.success()
        val newer = latest.takeIf { AppUpdate.isNewer(it, BuildConfig.RELEASE_BUILD, BuildConfig.BUILD_TIME_MS) }
        AppUpdateCache.found = newer
        AppUpdateCache.checkedAtMs = android.os.SystemClock.elapsedRealtime()

        val prefs = applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val lastTag = prefs.getString(KEY_NOTIFIED_TAG, "").orEmpty()
        if (AppUpdate.shouldNotify(latest, BuildConfig.RELEASE_BUILD, BuildConfig.BUILD_TIME_MS, lastTag)) {
            if (notify(applicationContext, latest)) {
                prefs.edit().putString(KEY_NOTIFIED_TAG, latest.tag).apply()
            }
        }
        return Result.success()
    }

    companion object {
        private const val WORK_NAME = "app_update_check"
        private const val CHANNEL_ID = "app_updates"
        private const val NOTIFICATION_ID = 0x5550
        private const val PREFS = "app_update"
        private const val KEY_NOTIFIED_TAG = "notified_tag"

        /** Safe to call on every launch: an existing daily check is kept as it is. */
        fun schedule(context: Context) {
            if (!AppUpdate.canCheck(BuildConfig.RELEASE_BUILD, BuildConfig.BUILD_TIME_MS)) return
            val request = PeriodicWorkRequestBuilder<AppUpdateCheckWorker>(1, TimeUnit.DAYS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setInitialDelay(1, TimeUnit.HOURS)
                .build()
            runCatching {
                WorkManager.getInstance(context)
                    .enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, request)
            }
        }

        /** Returns false when the phone won't let the app post notifications. */
        private fun notify(context: Context, release: AppRelease): Boolean {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                PackageManager.PERMISSION_GRANTED
            ) return false
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                manager.createNotificationChannel(
                    NotificationChannel(CHANNEL_ID, "App updates", NotificationManager.IMPORTANCE_DEFAULT).apply {
                        description = "Tells you when a new version of JobSite Quote is ready"
                    }
                )
            }
            val open = PendingIntent.getActivity(
                context,
                NOTIFICATION_ID,
                Intent(context, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val buildLabel = if (release.build > 0) "build ${release.build}" else release.tag
            val notification = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle("JobSite Quote update ready")
                .setContentText("Tap to open the app and install $buildLabel. Your data stays.")
                .setCategory(NotificationCompat.CATEGORY_RECOMMENDATION)
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setContentIntent(open)
                .setAutoCancel(true)
                .build()
            return runCatching {
                NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, notification)
            }.isSuccess
        }
    }
}
