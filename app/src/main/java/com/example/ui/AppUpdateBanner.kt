package com.example.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.BuildConfig
import com.example.data.AppUpdateCache
import com.example.data.AppUpdateProgress
import com.example.data.AppUpdateService
import com.example.data.AppUpdater
import com.example.domain.AppUpdate

private const val RECHECK_AFTER_MS = 60 * 60 * 1000L


/**
 * A strip across the top of every tab when a newer build has been released. Tapping it downloads
 * the new build inside the app and hands it to Android's installer (see AppUpdater); the X hides
 * it until the app is next opened. Checks when the app opens and when it
 * comes back to the front, at most once an hour, and stays hidden when offline. While the app is
 * closed, AppUpdateCheckWorker checks once a day and posts a phone notification instead.
 */
@Composable
fun AppUpdateBanner(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var update by remember { mutableStateOf(AppUpdateCache.found) }
    var dismissedTag by rememberSaveable { mutableStateOf("") }
    var resumeCount by remember { mutableStateOf(0) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) resumeCount++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(resumeCount) {
        if (resumeCount == 0) return@LaunchedEffect
        // The daily background check may have found one since this screen last looked
        update = AppUpdateCache.found
        if (!AppUpdate.canCheck(BuildConfig.RELEASE_BUILD, BuildConfig.BUILD_TIME_MS)) return@LaunchedEffect
        val now = SystemClock.elapsedRealtime()
        val checkedAt = AppUpdateCache.checkedAtMs
        if (checkedAt != 0L && now - checkedAt < RECHECK_AFTER_MS) return@LaunchedEffect
        // Offline or an error: keep whatever was showing and try again next time
        val latest = AppUpdateService.fetchLatestRelease() ?: return@LaunchedEffect
        AppUpdateCache.checkedAtMs = now
        AppUpdateCache.found = latest.takeIf {
            AppUpdate.isNewer(it, BuildConfig.RELEASE_BUILD, BuildConfig.BUILD_TIME_MS)
        }
        update = AppUpdateCache.found
    }

    // Ask once, the first time an update shows, so the next one can arrive as a phone notification
    val notificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }
    LaunchedEffect(update) {
        if (update == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return@LaunchedEffect
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        ) return@LaunchedEffect
        val prefs = context.getSharedPreferences("app_update", Context.MODE_PRIVATE)
        if (prefs.getBoolean("asked_notifications", false)) return@LaunchedEffect
        prefs.edit().putBoolean("asked_notifications", true).apply()
        notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    val release = update ?: return
    val progress by AppUpdater.progress.collectAsState()
    var askedToAllow by rememberSaveable { mutableStateOf(false) }
    val busy = progress is AppUpdateProgress.Downloading || progress is AppUpdateProgress.Installing
    if (release.tag == dismissedTag && progress is AppUpdateProgress.Idle) return

    fun open(intent: Intent) {
        try {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {
            // Nothing on this phone can open it; leave the banner as it is
        }
    }

    val onTap: () -> Unit = {
        when (val p = progress) {
            is AppUpdateProgress.NeedsConfirm -> open(p.confirm)
            // The in-app route failed: fall back to a plain browser download
            is AppUpdateProgress.Failed -> {
                AppUpdater.reset()
                open(Intent(Intent.ACTION_VIEW, Uri.parse(release.apkUrl)))
            }
            is AppUpdateProgress.Idle -> {
                if (AppUpdater.mayInstall(context)) {
                    AppUpdater.start(context, release)
                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    // One-time switch per phone: "Allow from this source"
                    askedToAllow = true
                    open(
                        Intent(
                            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                            Uri.parse("package:${context.packageName}")
                        )
                    )
                }
            }
            else -> Unit
        }
    }

    val (headline, detail) = when (val p = progress) {
        is AppUpdateProgress.Downloading ->
            (if (p.percent >= 0) "Downloading update… ${p.percent}%" else "Downloading update…") to
                "Keep the app open."
        is AppUpdateProgress.Installing -> "Installing update…" to "The app will close. Open it again when it's done."
        is AppUpdateProgress.NeedsConfirm -> "Tap to finish updating" to "Then tap Update on Android's prompt."
        is AppUpdateProgress.Failed -> "Update didn't install — tap to download instead" to p.reason
        is AppUpdateProgress.Idle ->
            if (askedToAllow && !AppUpdater.mayInstall(context)) {
                "Allow updates, then tap here again" to "Turn on \"Allow from this source\" for JobSite Quote."
            } else {
                "Update available — tap to update" to "Downloads and installs here. Your data stays."
            }
    }

    Surface(
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        modifier = modifier
            .fillMaxWidth()
            .testTag("app_update_banner")
    ) {
        Column {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = !busy, onClick = onTap)
                    .padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.SystemUpdate,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(10.dp))
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(vertical = 6.dp)
                ) {
                    Text(
                        text = headline,
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
                    )
                    Text(text = detail, style = MaterialTheme.typography.bodySmall)
                }
                if (!busy) {
                    IconButton(
                        onClick = {
                            AppUpdater.reset()
                            dismissedTag = release.tag
                        },
                        modifier = Modifier.testTag("app_update_dismiss")
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Dismiss update notice",
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
            when (val p = progress) {
                is AppUpdateProgress.Downloading ->
                    if (p.percent >= 0) {
                        LinearProgressIndicator(
                            progress = { p.percent / 100f },
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                is AppUpdateProgress.Installing -> LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                else -> Unit
            }
        }
    }
}
