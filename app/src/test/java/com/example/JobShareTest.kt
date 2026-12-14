package com.example

import com.example.share.JobShare
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class JobShareTest {
    @Test fun pathsMapToTheRightQuestion() {
        assertEquals(JobShare.Ask.Jobs, JobShare.route(listOf("jobs")))
        assertEquals(JobShare.Ask.Calendar, JobShare.route(listOf("calendar")))
        assertEquals(JobShare.Ask.Items(12), JobShare.route(listOf("jobs", "12", "items")))
        assertEquals(JobShare.Ask.Notes(12), JobShare.route(listOf("jobs", "12", "notes")))
        assertEquals(JobShare.Ask.Photos(12), JobShare.route(listOf("jobs", "12", "photos")))
        assertEquals(JobShare.Ask.Photo(7), JobShare.route(listOf("photo", "7")))
    }

    @Test fun anythingElseIsRefused() {
        listOf(
            emptyList(), listOf("clients"), listOf("jobs", "12"), listOf("jobs", "x", "items"), listOf("jobs", "-1", "items"),
            listOf("jobs", "12", "invoices"), listOf("photo"), listOf("photo", "0"), listOf("jobs", "12", "items", "extra"),
            listOf("jobs", "1 OR 1=1", "items"),
        ).forEach { assertNull(it.toString(), JobShare.route(it)) }
    }

    @Test fun questionsOnlyReadAndNeverTakeTheirWordingFromTheCaller() {
        listOf(JobShare.JOBS_SQL, JobShare.ITEMS_SQL, JobShare.NOTES_SQL, JobShare.PHOTOS_SQL, JobShare.CALENDAR_SQL, JobShare.PHOTO_PATH_SQL).forEach { sql ->
            val s = sql.trim().uppercase()
            assertTrue(s.startsWith("SELECT"))
            listOf("INSERT", "UPDATE", "DELETE", "DROP", "ALTER", "ATTACH", "PRAGMA").forEach { word -> assertFalse("$word in $sql", Regex("\\b$word\\b").containsMatchIn(s)) }
            assertFalse(s.contains(";"))
        }
        // the photo list never gives out where a photo is stored
        assertFalse(JobShare.PHOTOS_SQL.contains("filePath"))
    }

    @Test fun photosMustBeInsideTheAppsOwnFolders() {
        val roots = listOf("/data/user/0/app/files", "/data/user/0/app/cache")
        assertTrue(JobShare.inside("/data/user/0/app/files/photos/a.jpg", roots))
        assertFalse(JobShare.inside("/data/user/0/app/files-other/a.jpg", roots))
        assertFalse(JobShare.inside("/data/user/0/app/databases/jobsite_quote_db", roots))
        assertFalse(JobShare.inside("/sdcard/a.jpg", roots))
    }

    @Test fun onlyFieldBrainIsNamed() {
        assertEquals("com.fieldbrain.app", JobShare.FIELD_BRAIN)
        assertEquals(64, JobShare.FIELD_BRAIN_CERT.length)
    }
}
