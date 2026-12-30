package com.example

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import androidx.test.core.app.ApplicationProvider
import com.example.data.BackupWriter
import com.example.data.ChangeOrderEntity
import com.example.data.EstimateEntity
import com.example.data.EstimateLineItemEntity
import com.example.data.EstimateStatus
import com.example.data.FolderSink
import com.example.data.GlobalSettings
import com.example.data.JobReceiptEntity
import com.example.data.LaborEntryEntity
import com.example.data.ProjectPhotoEntity
import com.example.data.SettingsStore
import com.example.data.ZipSink
import com.example.domain.BackupData
import com.example.domain.BackupSource
import com.example.domain.DailyLog
import com.example.domain.JobBackup
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.zip.ZipInputStream
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** A drive the way the phone's folder picker hands it over, kept in a normal folder. The test library can't run a DocumentsProvider. */
class FakeDrive : ContentProvider() {
    companion object { lateinit var dir: File; var full = false }
    private fun file(id: String) = File(dir, id.removePrefix("root").removePrefix("/"))
    override fun onCreate() = true
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, args: Array<out String>?, sort: String?): Cursor {
        val id = DocumentsContract.getDocumentId(uri)
        val shown = if (uri.lastPathSegment == "children") file(id).listFiles().orEmpty().map { "$id/${it.name}" } else listOf(id)
        return MatrixCursor(projection!!).apply {
            shown.forEach {
                val f = file(it)
                newRow().add(Document.COLUMN_DOCUMENT_ID, it).add(Document.COLUMN_DISPLAY_NAME, if (it == "root") "T7" else f.name)
                    .add(Document.COLUMN_MIME_TYPE, if (f.isDirectory) Document.MIME_TYPE_DIR else "application/octet-stream").add(Document.COLUMN_SIZE, f.length())
            }
        }
    }
    @Suppress("DEPRECATION")
    override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        check(method == "android:createDocument") { method }
        val parent = extras!!.getParcelable<Uri>("uri")!!
        val name = extras.getString(Document.COLUMN_DISPLAY_NAME)!!
        val id = DocumentsContract.getDocumentId(parent)
        val f = File(file(id), name)
        check(!f.exists()) { "made twice: $name" }
        if (extras.getString(Document.COLUMN_MIME_TYPE) == Document.MIME_TYPE_DIR) f.mkdir() else f.createNewFile()
        return Bundle().apply { putParcelable("uri", DocumentsContract.buildDocumentUriUsingTree(parent, "$id/$name")) }
    }
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (full) throw java.io.FileNotFoundException("No space left")
        return ParcelFileDescriptor.open(file(DocumentsContract.getDocumentId(uri)), ParcelFileDescriptor.parseMode(mode))
    }
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, args: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, args: Array<out String>?) = 0
}

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36])
class JobBackupTest {
    @get:Rule val temp = TemporaryFolder()
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val may1 = DailyLog.dayStart("2026-05-01") + 9 * 3_600_000L
    private val now = DailyLog.dayStart("2026-12-30") + 12 * 3_600_000L
    private lateinit var data: BackupData
    private val writer = BackupWriter { it.write("db".toByteArray()) }

    @Before
    fun setUp() {
        FakeDrive.full = false
        FakeDrive.dir = temp.newFolder("drive")
        val picture = temp.newFile("p.jpg").apply { writeText("picture") }
        val job = EstimateEntity(id = 700_123, projectTitle = "Deck: 12/16?", clientName = "Sample One", jobAddress = "1 Example St", status = EstimateStatus.WON_IN_PROGRESS.wireValue, approvedAtMs = may1, createdAt = may1, updatedAt = now)
        data = BackupData(
            settings = GlobalSettings(contractorCompany = "Sample Co"),
            jobs = listOf(job, EstimateEntity(id = 2, projectTitle = "Empty one", createdAt = may1)),
            lines = listOf(EstimateLineItemEntity(id = 1, estimateId = job.id, category = "Framing", itemName = "=2x4, \"stud\"", qty = 3.0, unit = "each", wastePct = 0.0, unitMaterialCost = 3.985, laborHours = 1.0)),
            changeOrders = listOf(ChangeOrderEntity(id = 1, estimateId = job.id, coNumber = "CO-1", title = "Stairs")),
            receipts = listOf(
                JobReceiptEntity(id = 11, estimateId = job.id, vendorName = "Lowe's", receiptDate = "2026-05-02", totalAmount = 40.0, photoPath = picture.path, createdAt = may1),
                JobReceiptEntity(id = 12, estimateId = job.id, vendorName = "Depot", totalAmount = 5.0, createdAt = may1)
            ),
            photos = listOf(
                ProjectPhotoEntity(id = 5, estimateId = job.id, filePath = picture.path, caption = "Footer", takenAt = may1),
                ProjectPhotoEntity(id = 6, estimateId = job.id, filePath = "/gone.jpg", takenAt = may1)
            ),
            labor = listOf(LaborEntryEntity(id = 3, estimateId = job.id, workerUid = "a", workerName = "Mike", startedAt = may1, endedAt = may1 + 7_200_000L)),
            dailyLog = mapOf(DailyLog.Key("2026-05-01", job.id, DailyLog.Question.WORK) to "Dug footers")
        )
    }

    private val folder = "Jobs/2026-05-01 Deck 12 16 - Sample One #00123"

    private fun drive() = FakeDrive.dir.walk().filter { it.isFile }.associateBy { it.relativeTo(FakeDrive.dir).path }

    private fun plugIn(): FolderSink {
        if (drives++ == 0) Robolectric.buildContentProvider(FakeDrive::class.java).create("drive")
        return FolderSink(context.contentResolver, DocumentsContract.buildTreeDocumentUri("drive", "root"))
    }
    private var drives = 0

    @Test
    fun everyJobGetsItsOwnFolderSortedByWhatItIs() {
        val zip = ByteArrayOutputStream()
        val result = runBlocking { ZipSink(zip).use { writer.write(data, it, now) } }
        val files = mutableMapOf<String, String>()
        ZipInputStream(zip.toByteArray().inputStream()).use { z -> generateSequence { z.nextEntry }.forEach { files[it.name] = z.readBytes().toString(Charsets.UTF_8) } }

        val job = "Job Quotes/$folder"
        assertTrue(files.keys.toString(), files.keys.containsAll(listOf(
            "Job Quotes/READ ME.txt", "$job/Job details.txt", "$job/1 Quote/Quote items.csv", "$job/2 Change orders/Change orders.csv",
            "$job/3 Photos/2026-05-01 0900 #00005.jpg", "$job/3 Photos/Photo list.csv", "$job/4 Receipts/2026-05-02 Lowe's #00011.jpg", "$job/4 Receipts/Receipts.csv",
            "$job/5 Worker hours/Worker hours.csv", "$job/8 Daily logs/Daily logs.csv", "Job Quotes/Company lists/2026-12-30/All jobs.csv", "Job Quotes/App data/2026-12-30/jobsite_quote_db"
        )))
        // Not run as a formula, and the commas and quotes stay in one cell
        assertTrue(files.getValue("$job/1 Quote/Quote items.csv").contains("Framing,\"'=2x4, \"\"stud\"\"\",,3,each,0,3.985,1,"))
        assertTrue(files.getValue("$job/5 Worker hours/Worker hours.csv").contains("Mike,2026-05-01 9:00 AM,2026-05-01 11:00 AM,0,2.00,"))
        assertTrue(files.getValue("$job/8 Daily logs/Daily logs.csv").contains("2026-05-01,Work done,Dug footers"))
        // A job with nothing on it doesn't get a pile of empty folders
        assertEquals(1, files.keys.count { "Empty one" in it })
        // What isn't there is said, on the page and in the folder
        assertTrue(result.notCopied.toString(), result.notCopied.any { "#00006.jpg: not on this phone" in it })
        // The test library can't draw PDFs, which is what a quote that can't be drawn looks like
        assertTrue(result.notCopied.any { "Quote 2026-05-01.pdf: the PDF couldn't be made" in it })
        assertTrue(files.getValue("Job Quotes/READ ME.txt").contains("1 receipt has no picture on this phone"))
    }

    @Test
    fun aSecondBackupToTheDriveAddsWhatsNewAndDeletesNothing() {
        val first = runBlocking { writer.write(data, plugIn(), now) }
        assertEquals(0, first.alreadyThere)
        val before = drive()
        assertTrue(before.keys.toString(), "Job Quotes/$folder/3 Photos/2026-05-01 0900 #00005.jpg" in before)

        // Next day: the job got a new name, a receipt was deleted, the other job is gone
        val renamed = data.copy(jobs = listOf(data.jobs[0].copy(projectTitle = "Big deck")), receipts = data.receipts.drop(1))
        val second = runBlocking { writer.write(renamed, plugIn(), now + 86_400_000L) }
        assertEquals(1, second.alreadyThere)
        val after = drive()
        assertTrue(after.keys.containsAll(before.keys))
        assertTrue(after.keys.none { "Big deck" in it })
        assertTrue(after.getValue("Job Quotes/$folder/Job details.txt").readText().startsWith("Big deck"))
        assertTrue("Job Quotes/Company lists/2026-12-31/All jobs.csv" in after && "Job Quotes/Company lists/2026-12-30/All jobs.csv" in after)
    }

    @Test
    fun aFullDriveStopsTheBackupInsteadOfLookingDone() {
        val sink = plugIn()
        FakeDrive.full = true
        assertThrows(IOException::class.java) { runBlocking { writer.write(data, sink, now) } }
        assertFalse("Job Quotes/READ ME.txt" in drive())
    }

    @Test
    fun officeTimeAndPunchedLunchesAreInTheHours() {
        val hour = 3_600_000L
        fun punch(id: Long, job: Long, from: Long, to: Long) = LaborEntryEntity(id = id, estimateId = job, workerUid = "a", workerName = "Mike", startedAt = from, endedAt = to)
        val job = data.jobs[0].id
        val office = EstimateEntity.OFFICE_ID
        val files = JobBackup.files(data.copy(
            jobs = data.jobs + EstimateEntity.office(),
            labor = listOf(punch(1, job, may1, may1 + 3 * hour), punch(2, job, may1 + 3 * hour + hour / 2, may1 + 6 * hour), punch(3, office, may1 + 6 * hour, may1 + 7 * hour))
        ), now)
        fun text(folder: String, name: String) = (files.single { it.folders.first() == folder && it.name == name }.source as BackupSource.Text).text
        // The half hour between the two punches is the lunch
        assertTrue(text("Jobs", "Worker hours.csv").contains("2026-05-01 12:30 PM,2026-05-01 3:00 PM,0,2.50,,30"))
        assertTrue(text("Office time", "Worker hours.csv").contains("Mike,2026-05-01 3:00 PM,2026-05-01 4:00 PM,0,1.00,"))
        assertTrue(text("Company lists", "All worker hours.csv").contains("Office,#99999,Mike"))
        // Office isn't a job, so it has no quote and isn't counted as one
        assertEquals(1, files.count { it.folders.first() == "Office time" })
        assertFalse(text("Company lists", "All jobs.csv").contains("Office"))
    }

    @Test
    fun namesWorkOnADriveSetUpForWindows() {
        assertEquals("a b c", JobBackup.safeName("a/b:c. "))
        assertEquals("", JobBackup.safeName("???"))
        val names = JobBackup.files(data, now).flatMap { it.folders + it.name }
        assertTrue(names.none { n -> n.any { it in "\\/:*?\"<>|" } || n.endsWith(".") || n.endsWith(" ") })
    }

    @Test
    fun aDraftKeepsOneQuoteAndASentOneIsNamedByItsDay() {
        fun pdf(e: EstimateEntity) = JobBackup.files(data.copy(jobs = listOf(e)), now).single { it.source is BackupSource.QuotePdf }.name
        assertEquals("Quote 2026-05-01.pdf", pdf(data.jobs[0]))
        assertEquals("Quote.pdf", pdf(data.jobs[0].copy(status = EstimateStatus.DRAFT.wireValue, approvedAtMs = null)))
    }

    @Test
    fun theGeminiKeyStaysOffTheDrive() = runBlocking {
        val store = SettingsStore(context)
        store.saveCachedAdminGeminiConfig("uid", "co", "sample-key", "ok", "", now)
        assertEquals("sample-key", store.getCachedAdminGeminiConfig("uid", "co")?.apiKey)
        assertTrue(store.backupValues().none { "gemini" in it.key || "sample-key" in it.value })
    }
}
