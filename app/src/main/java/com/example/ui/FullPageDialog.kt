package com.example.ui

import android.os.Build
import android.view.Window
import android.view.WindowInsets
import android.view.WindowManager
import androidx.annotation.RequiresApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat

/**
 * A dialog that fills the whole phone. Every full-page dialog has to use this, not a plain [Dialog]: on Android 15
 * and up a plain one is as tall as the screen but starts under the status bar, so its bottom buttons run off the phone.
 * decorFitsSystemWindows = false alone doesn't stop that. The page has to add systemBarsPadding() itself, and
 * imePadding() if it has anything to type in. [blackPage] is for photo and camera pages, which are black in light mode too.
 */
@Composable
internal fun FullPageDialog(onDismissRequest: () -> Unit, blackPage: Boolean = false, content: @Composable () -> Unit) {
    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false, decorFitsSystemWindows = false)
    ) {
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        if (window != null && Build.VERSION.SDK_INT >= 35) {
            // The page is behind the clock and battery now, so they have to show up against it
            val darkIcons = !blackPage && MaterialTheme.colorScheme.surface.luminance() > 0.5f
            SideEffect { coverWholeScreen(window, darkIcons) }
        }
        content()
    }
}

/** The same settings newer versions of Compose use. Older Androids measure the screen without the bars, so they don't need it. */
@RequiresApi(35)
private fun coverWholeScreen(window: Window, darkIcons: Boolean) {
    WindowCompat.getInsetsController(window, window.decorView).apply {
        isAppearanceLightStatusBars = darkIcons
        isAppearanceLightNavigationBars = darkIcons
    }
    val attributes = window.attributes
    if (attributes.fitInsetsTypes == 0) return
    attributes.fitInsetsTypes = 0
    attributes.fitInsetsSides = 0
    attributes.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
    window.attributes = attributes
    // The page moves itself up for the keyboard with imePadding(). This stops the phone from moving it a second time.
    window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING)
}

/**
 * The most height a pop-up has between the status bar and the bottom of the phone. One that grows with what's in it
 * needs this, or its last buttons run off the phone the same way. It asks the phone, because a pop-up is told the bars
 * are zero tall. Every dialog with usePlatformDefaultWidth = false needs it. [most] caps it lower on a tall phone.
 */
@Composable
internal fun tallestDialog(most: Dp = Dp.Infinity): Dp {
    if (Build.VERSION.SDK_INT < 35) return most
    val context = LocalContext.current
    val room = remember(context, LocalConfiguration.current) {
        val metrics = context.getSystemService(WindowManager::class.java).currentWindowMetrics
        val bars = metrics.windowInsets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
        metrics.bounds.height() - bars.top - bars.bottom
    }
    return minOf(most, with(LocalDensity.current) { room.toDp() })
}
