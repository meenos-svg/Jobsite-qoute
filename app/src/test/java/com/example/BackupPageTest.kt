package com.example

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import com.example.data.BackupResult
import com.example.ui.BackupContent
import com.example.ui.BackupState
import com.example.ui.theme.JobSiteQuoteTheme
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Set SCREEN_DIR to save pictures. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w360dp-h740dp-night-xxhdpi")
class BackupPageTest {
    @get:Rule val rule = createAndroidComposeRule<androidx.activity.ComponentActivity>()
    private val taps = mutableListOf<String>()

    private fun show(state: BackupState, name: String) {
        rule.setContent { JobSiteQuoteTheme { BackupContent(state, 0L, { taps += "folder" }, { taps += "zip" }, { taps += "stop" }, { taps += "close" }) } }
        rule.waitForIdle()
        val dir = System.getenv("SCREEN_DIR") ?: return
        rule.runOnUiThread {
            val v = rule.activity.window.decorView
            val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
            v.draw(Canvas(b))
            File(dir, "$name.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
    }

    @Test
    fun bothWaysToSaveAreOnThePage() {
        show(BackupState.Ready, "backup-ready")
        rule.onNodeWithTag("backup_folder").assertIsDisplayed().performClick()
        rule.onNodeWithTag("backup_zip").assertIsDisplayed().performClick()
        assertEquals(listOf("folder", "zip"), taps)
    }

    @Test
    fun itSaysHowFarItIsAndCanBeStopped() {
        show(BackupState.Working(140, 412), "backup-working")
        rule.onNodeWithTag("backup_progress").assertTextContains("Copying 140 of 412")
        rule.onNodeWithTag("backup_stop").performClick()
        assertEquals(listOf("stop"), taps)
    }

    @Test
    fun whatIsntInTheBackupIsSaid() {
        show(BackupState.Done(BackupResult(23, 412, 0, listOf("4 receipts have no picture on this phone. Receipt pictures stay on the phone that took them.")), folder = true), "backup-done")
        rule.onNodeWithTag("backup_done").assertTextContains("Backed up 23 jobs")
        rule.onNodeWithTag("backup_missing").assertIsDisplayed()
    }
}
