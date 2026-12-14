package com.example.data

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.util.Log
import com.example.domain.AppRelease
import com.example.domain.AppUpdate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** Where an in-app update has got to. The banner draws itself from this. */
sealed interface AppUpdateProgress {
    data object Idle : AppUpdateProgress
    /** [percent] is 0..100, or -1 when the size isn't known. */
    data class Downloading(val percent: Int) : AppUpdateProgress
    data object Installing : AppUpdateProgress
    /** Android wants the user to confirm; [confirm] opens its "Update this app?" prompt. */
    data class NeedsConfirm(val confirm: Intent) : AppUpdateProgress
    data class Failed(val reason: String) : AppUpdateProgress
}

/**
 * Downloads a released APK inside the app and hands it to Android's installer, so updating is
 * "tap the banner, tap Update" instead of a browser download. Android checks that the APK is
 * signed with the same key as the installed app and refuses it otherwise.
 */
object AppUpdater {
    private const val TAG = "AppUpdater"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _progress = MutableStateFlow<AppUpdateProgress>(AppUpdateProgress.Idle)
    val progress: StateFlow<AppUpdateProgress> = _progress

    /** Android 8+ asks once per phone before an app may install updates. */
    fun mayInstall(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O || context.packageManager.canRequestPackageInstalls()

    fun reset() {
        _progress.value = AppUpdateProgress.Idle
    }

    fun start(context: Context, release: AppRelease) {
        val busy = _progress.value
        if (busy is AppUpdateProgress.Downloading || busy is AppUpdateProgress.Installing) return
        val app = context.applicationContext
        _progress.value = AppUpdateProgress.Downloading(0)
        scope.launch {
            try {
                val apk = download(app, release.apkUrl)
                val archive = app.packageManager.getPackageArchiveInfo(apk.path, 0)
                if (archive?.packageName != app.packageName) {
                    apk.delete()
                    _progress.value = AppUpdateProgress.Failed("The download wasn't a JobSite Quote update.")
                    return@launch
                }
                _progress.value = AppUpdateProgress.Installing
                install(app, apk)
            } catch (e: Exception) {
                Log.e(TAG, "In-app update failed", e)
                _progress.value = AppUpdateProgress.Failed(
                    if (e is java.io.IOException) "The download stopped. Check your connection."
                    else e.message ?: "The update couldn't be installed."
                )
            }
        }
    }

    private fun download(app: Context, url: String): File {
        val dir = File(app.cacheDir, "updates").apply {
            mkdirs()
            listFiles()?.forEach { it.delete() }
        }
        val target = File(dir, "update.apk")
        var connection: HttpURLConnection? = null
        try {
            connection = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 30_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "JobSiteQuoteAndroid/1.0")
            }
            if (connection.responseCode !in 200..299) {
                throw java.io.IOException("Download answered ${connection.responseCode}")
            }
            val total = connection.contentLength.toLong()
            var done = 0L
            var shown = 0
            connection.inputStream.use { input ->
                target.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        done += read
                        val percent = AppUpdate.percent(done, total)
                        if (percent != shown) {
                            shown = percent
                            _progress.value = AppUpdateProgress.Downloading(percent)
                        }
                    }
                }
            }
            if (total > 0 && done != total) throw java.io.IOException("Download ended early")
            return target
        } finally {
            connection?.disconnect()
        }
    }

    private fun install(app: Context, apk: File) {
        val installer = app.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(app.packageName)
            setSize(apk.length())
            // Android 12+: an app updating itself may be allowed to skip the confirm prompt
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
        }
        val sessionId = installer.createSession(params)
        installer.openSession(sessionId).use { session ->
            session.openWrite("base.apk", 0, apk.length()).use { out ->
                apk.inputStream().use { it.copyTo(out, 64 * 1024) }
                session.fsync(out)
            }
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0)
            val result = PendingIntent.getBroadcast(
                app, sessionId, Intent(app, AppUpdateResultReceiver::class.java), flags
            )
            session.commit(result.intentSender)
        }
    }

    /** Called by [AppUpdateResultReceiver] with what Android's installer said. */
    internal fun onInstallerResult(context: Context, status: Int, message: String?, confirm: Intent?) {
        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                if (confirm == null) {
                    _progress.value = AppUpdateProgress.Failed("Android didn't offer the update prompt.")
                    return
                }
                confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                _progress.value = AppUpdateProgress.NeedsConfirm(confirm)
                // Works while the app is on screen; otherwise the banner offers "tap to finish"
                try {
                    context.startActivity(confirm)
                } catch (e: Exception) {
                    Log.w(TAG, "Couldn't open the update prompt by itself", e)
                }
            }
            // The app is normally replaced and closed before this arrives
            PackageInstaller.STATUS_SUCCESS -> _progress.value = AppUpdateProgress.Idle
            // The user pressed Cancel on the prompt: back to "Update available"
            PackageInstaller.STATUS_FAILURE_ABORTED -> _progress.value = AppUpdateProgress.Idle
            else -> {
                Log.w(TAG, "Installer refused the update: $status $message")
                _progress.value = AppUpdateProgress.Failed(
                    when (status) {
                        PackageInstaller.STATUS_FAILURE_STORAGE -> "Not enough free space on this phone."
                        PackageInstaller.STATUS_FAILURE_CONFLICT,
                        PackageInstaller.STATUS_FAILURE_INCOMPATIBLE ->
                            "This phone's copy can't be updated in place."
                        else -> "Android couldn't install the update."
                    }
                )
            }
        }
    }
}

class AppUpdateResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        @Suppress("DEPRECATION")
        val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
        AppUpdater.onInstallerResult(
            context, status, intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE), confirm
        )
    }
}
