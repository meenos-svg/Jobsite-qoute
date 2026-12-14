package com.example.ui

import android.content.Intent
import android.net.Uri
import android.os.SystemClock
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.BuildConfig
import com.example.data.AppUpdateService
import com.example.domain.AppRelease
import com.example.domain.AppUpdate

private const val RECHECK_AFTER_MS = 60 * 60 * 1000L

/** When GitHub last answered; kept outside the composable so rotating the phone doesn't re-ask. */
private var lastCheckedAtMs = 0L
private var lastFoundUpdate: AppRelease? = null

/**
 * A strip across the top of every tab when a newer build has been released. Tapping it downloads
 * the new APK; the X hides it until the app is next opened. Checks when the app opens and when it
 * comes back to the front, at most once an hour, and stays hidden when offline.
 */
@Composable
fun AppUpdateBanner(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var update by remember { mutableStateOf(lastFoundUpdate) }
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
        if (!AppUpdate.canCheck(BuildConfig.RELEASE_BUILD, BuildConfig.BUILD_TIME_MS)) return@LaunchedEffect
        val now = SystemClock.elapsedRealtime()
        if (lastCheckedAtMs != 0L && now - lastCheckedAtMs < RECHECK_AFTER_MS) return@LaunchedEffect
        // Offline or an error: keep whatever was showing and try again next time
        val latest = AppUpdateService.fetchLatestRelease() ?: return@LaunchedEffect
        lastCheckedAtMs = now
        lastFoundUpdate = latest.takeIf {
            AppUpdate.isNewer(it, BuildConfig.RELEASE_BUILD, BuildConfig.BUILD_TIME_MS)
        }
        update = lastFoundUpdate
    }

    val release = update ?: return
    if (release.tag == dismissedTag) return

    Surface(
        color = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
        modifier = modifier
            .fillMaxWidth()
            .testTag("app_update_banner")
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .clickable {
                    try {
                        context.startActivity(
                            Intent(Intent.ACTION_VIEW, Uri.parse(release.apkUrl))
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    } catch (_: Exception) {
                        // No browser to hand the download to; nothing useful to do
                    }
                }
                .padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp)
        ) {
            Icon(
                imageVector = Icons.Default.SystemUpdate,
                contentDescription = null,
                modifier = Modifier.size(20.dp)
            )
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Update available — tap to download",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)
                )
                Text(
                    text = "Then open the download and tap Update. Your data stays.",
                    style = MaterialTheme.typography.bodySmall
                )
            }
            IconButton(
                onClick = { dismissedTag = release.tag },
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
}
