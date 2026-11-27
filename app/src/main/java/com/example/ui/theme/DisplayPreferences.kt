package com.example.ui.theme

import android.content.Context
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * Per-device display preferences (not synced to the company workspace),
 * so each phone can choose what reads best on its own screen.
 */
object DisplayPreferences {
    private const val PREFS_NAME = "jobsite_display_prefs"
    private const val KEY_OUTDOOR_MODE = "outdoor_high_contrast"

    fun isOutdoorMode(context: Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_OUTDOOR_MODE, false)

    fun setOutdoorMode(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_OUTDOOR_MODE, enabled)
            .apply()
    }
}

/** Outdoor (high-contrast) mode state, provided at the app root so any screen can show the toggle. */
class OutdoorModeState(
    val enabled: Boolean,
    val setEnabled: (Boolean) -> Unit
)

val LocalOutdoorMode = staticCompositionLocalOf { OutdoorModeState(enabled = false, setEnabled = {}) }
