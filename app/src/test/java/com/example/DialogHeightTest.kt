package com.example

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class DialogHeightTest {
    /** On a real phone these run off the bottom, buttons and all, and the other tests can't see it happen. */
    @Test
    fun everyWidePopUpStopsAtTheBottomOfThePhone() {
        val files = File("src/main/java").walk().filter { it.extension == "kt" && it.name != "FullPageDialog.kt" }.toList()
        assertTrue("Looking in the wrong folder: ${File(".").absolutePath}", files.size > 50)
        val missing = files.filter { f ->
            val text = f.readText()
            Regex("""DialogProperties\([^)]*usePlatformDefaultWidth = false""").findAll(text).count() > Regex("""tallestDialog\(""").findAll(text).count()
        }.map { it.name }
        assertEquals("Use FullPageDialog, or add heightIn(max = tallestDialog())", emptyList<String>(), missing)
    }
}
