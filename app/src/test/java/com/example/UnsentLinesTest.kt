package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.EstimateEntity
import com.example.data.EstimateLineItemEntity
import com.example.data.JobSiteDatabase
import com.example.data.JobSiteRepository
import com.example.data.LineSync
import com.example.data.SettingsStore
import com.example.data.UnsentLines
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/** Line edits made with no signal are remembered until the cloud confirms them, and shared photos survive a delete. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class UnsentLinesTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private lateinit var db: JobSiteDatabase
    private lateinit var repo: JobSiteRepository

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(context, JobSiteDatabase::class.java).allowMainThreadQueries().build()
        repo = JobSiteRepository(context, db, SettingsStore(context))
        repo.unsentLines.clearAll()
        runBlocking { repo.upsertEstimateFromCloud(EstimateEntity(id = 1, projectTitle = "Deck")) }
    }

    @After
    fun tearDown() = db.close()

    private fun line(id: Long, qty: Double = 1.0) = EstimateLineItemEntity(
        id = id, estimateId = 1, category = "Framing", itemName = "Stud", qty = qty, unit = "board",
        wastePct = 0.0, unitMaterialCost = 4.0, laborHours = 0.0
    )

    @Test
    fun editIsRememberedAfterTheAppRestarts() = runBlocking {
        repo.upsertLineItemFromCloud(line(10))
        assertTrue("a line from the cloud isn't unsent", repo.unsentLines.marks().isEmpty)
        repo.updateLineItem(line(10, qty = 5.0))

        val afterRestart = UnsentLines(context).marks()
        assertTrue(LineSync.keepLocal(10, line(10, qty = 5.0), afterRestart))
        assertFalse(LineSync.keepLocal(11, line(11), afterRestart))
    }

    @Test
    fun deletedLineStaysDeletedAndUndoBringsItBack() = runBlocking {
        repo.upsertLineItemFromCloud(line(10))
        repo.deleteLineItem(10)
        assertEquals(1L, repo.unsentLines.marks().deleted[10]?.first)
        assertTrue(LineSync.keepLocal(10, null, repo.unsentLines.marks()))

        repo.addLineItem(line(10))
        val marks = repo.unsentLines.marks()
        assertTrue(marks.deleted.isEmpty())
        assertTrue(10L in marks.changed)
    }

    @Test
    fun editDuringAnUploadKeepsItsMark() = runBlocking {
        repo.addLineItem(line(10))
        val sending = repo.unsentLines.marks()
        repo.updateLineItem(line(10, qty = 9.0))
        repo.unsentLines.clear(sending)
        assertTrue(10L in repo.unsentLines.marks().changed)
        repo.unsentLines.clear(repo.unsentLines.marks())
        assertTrue(repo.unsentLines.marks().isEmpty)
    }

    @Test
    fun replacingAllLinesMarksOldOnesDeletedAndNewOnesChanged() = runBlocking {
        repo.addLineItems(listOf(line(10), line(11)))
        repo.replaceEstimateLineItems(1, listOf(line(12)))
        val marks = repo.unsentLines.marks()
        assertEquals(setOf(10L, 11L), marks.deleted.keys)
        assertEquals(setOf(12L), marks.changed.keys)
        assertEquals(listOf(12L), repo.getLineItemsSnapshot(1).map { it.id })
    }

    @Test
    fun deletingADuplicateKeepsTheOriginalsPhotos() = runBlocking {
        val photo = File(File(context.filesDir, "jobsite_photos").apply { mkdirs() }, "a.jpg").apply { writeText("x") }
        val original = repo.getAllEstimatesSnapshot().first { it.id == 1L }
        repo.updateEstimate(original.copy(photoPathsSerialized = photo.path))
        val copyId = repo.duplicateEstimate(1)!!

        repo.deleteEstimate(copyId)
        assertTrue("the original still shows this photo", photo.exists())
        repo.deleteEstimate(1)
        assertFalse(photo.exists())
    }
}
