package com.example.share

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.ParcelFileDescriptor
import com.example.data.JobSiteDatabase
import com.example.data.JobSiteRepository
import com.example.data.SettingsStore
import com.example.domain.ScannedPrices
import java.io.File
import java.io.FileNotFoundException
import java.security.MessageDigest
import kotlinx.coroutines.runBlocking

/**
 * What another app may ask for, and the question put to the database for each. Kept apart from the provider so
 * it can be tested without a phone. Every question is fixed here: the asking app chooses which one, never its
 * wording, and nothing here can change the database.
 */
object JobShare {
    /** The only app allowed to read: Field Brain, and only the copy signed with its own key. */
    const val FIELD_BRAIN = "com.fieldbrain.app"
    const val FIELD_BRAIN_CERT = "69aa46e6c16cdb720b89510e3a2b133e42c704c174ec5140ce5ae4edcd821965"

    /** The one call that writes: a JSON list of number, name and price under [ITEMS] goes into the Price Book. */
    const val ADD_PRICES = "addPrices"
    const val ITEMS = "items"

    sealed class Ask {
        data object Jobs : Ask()
        data class Items(val jobId: Long) : Ask()
        data class Notes(val jobId: Long) : Ask()
        data class Photos(val jobId: Long) : Ask()
        data object Calendar : Ask()
        data class Photo(val photoId: Long) : Ask()
    }

    /** Which question a path stands for: "jobs", "jobs/12/items", "jobs/12/notes", "jobs/12/photos", "calendar", "photo/7". */
    fun route(segments: List<String>): Ask? {
        fun id(s: String) = s.toLongOrNull()?.takeIf { it > 0 }
        return when {
            segments == listOf("jobs") -> Ask.Jobs
            segments == listOf("calendar") -> Ask.Calendar
            segments.size == 2 && segments[0] == "photo" -> id(segments[1])?.let { Ask.Photo(it) }
            segments.size == 3 && segments[0] == "jobs" -> id(segments[1])?.let { job ->
                when (segments[2]) {
                    "items" -> Ask.Items(job)
                    "notes" -> Ask.Notes(job)
                    "photos" -> Ask.Photos(job)
                    else -> null
                }
            }
            else -> null
        }
    }

    const val JOBS_SQL = """
        SELECT e.id AS id, e.projectTitle AS title, e.clientName AS client, e.jobAddress AS address, e.status AS status,
               e.scopeNotes AS siteNotes, e.proposalScopeNarrative AS scope, e.scheduledDateMs AS startDateMs,
               e.createdAt AS createdAt, e.updatedAt AS updatedAt, e.isArchived AS archived, e.isClosedOut AS closedOut,
               e.isTimeAndMaterials AS timeAndMaterials, c.phone AS clientPhone, c.email AS clientEmail,
               (SELECT COUNT(*) FROM project_photos p WHERE p.estimateId = e.id) AS photoCount
        FROM estimates e LEFT JOIN clients c ON c.id = e.clientId
        ORDER BY e.updatedAt DESC"""

    const val ITEMS_SQL = """
        SELECT id, category, itemName AS name, qty, unit, wastePct, unitMaterialCost, laborHours
        FROM estimate_line_items WHERE estimateId = ? ORDER BY sortOrder, id"""

    const val NOTES_SQL = """
        SELECT id, noteText AS text, createdAt FROM offline_quick_notes WHERE estimateId = ? ORDER BY createdAt"""

    const val PHOTOS_SQL = """
        SELECT id, category, caption, takenAt FROM project_photos WHERE estimateId = ? ORDER BY sortOrder, takenAt"""

    const val CALENDAR_SQL = """
        SELECT id, kind, estimateId AS jobId, title, startMs, durationMinutes, location, notes
        FROM calendar_events ORDER BY startMs"""

    const val PHOTO_PATH_SQL = """SELECT filePath FROM project_photos WHERE id = ?"""

    /** True when [file] is inside one of the app's own folders, so a stored path can never point anywhere else. */
    fun inside(file: String, roots: List<String>): Boolean = roots.any { root -> file == root || file.startsWith(root.trimEnd('/') + "/") }
}

/**
 * Lets Field Brain, the owner's AI assistant on the same phone, read jobs, their items, notes and photos, and the
 * calendar. The one thing it may add is Price Book items the owner ticked on a store page ([JobShare.ADD_PRICES]);
 * nothing else can be added, changed or deleted through it. Any other app is turned away.
 */
class JobShareProvider : ContentProvider() {
    override fun onCreate(): Boolean = true

    private fun allowed(): Boolean {
        val ctx = context ?: return false
        val caller = callingPackage ?: return false
        if (caller == ctx.packageName) return true
        if (caller != JobShare.FIELD_BRAIN) return false
        return runCatching { JobShare.FIELD_BRAIN_CERT in signers(ctx, caller) }.getOrDefault(false)
    }

    @Suppress("DEPRECATION")
    private fun signers(ctx: Context, pkg: String): List<String> {
        val pm = ctx.packageManager
        val certs = if (Build.VERSION.SDK_INT >= 28) {
            val info = pm.getPackageInfo(pkg, PackageManager.GET_SIGNING_CERTIFICATES).signingInfo ?: return emptyList()
            // an app signed by several keys at once is not the Field Brain we know
            if (info.hasMultipleSigners()) return emptyList()
            info.signingCertificateHistory?.takeLast(1).orEmpty()
        } else {
            pm.getPackageInfo(pkg, PackageManager.GET_SIGNATURES).signatures?.takeIf { it.size == 1 }.orEmpty().toList()
        }
        return certs.map { c -> MessageDigest.getInstance("SHA-256").digest(c.toByteArray()).joinToString("") { "%02x".format(it) } }
    }

    private fun db(ctx: Context) = JobSiteDatabase.getInstance(ctx).openHelper.readableDatabase

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? {
        if (!allowed()) throw SecurityException("JobSite Quote shares its jobs with Field Brain only.")
        val ctx = context ?: return null
        return when (val ask = JobShare.route(uri.pathSegments)) {
            JobShare.Ask.Jobs -> db(ctx).query(JobShare.JOBS_SQL)
            JobShare.Ask.Calendar -> db(ctx).query(JobShare.CALENDAR_SQL)
            is JobShare.Ask.Items -> db(ctx).query(JobShare.ITEMS_SQL, arrayOf<Any>(ask.jobId))
            is JobShare.Ask.Notes -> db(ctx).query(JobShare.NOTES_SQL, arrayOf<Any>(ask.jobId))
            is JobShare.Ask.Photos -> db(ctx).query(JobShare.PHOTOS_SQL, arrayOf<Any>(ask.jobId))
            is JobShare.Ask.Photo, null -> null
        }
    }

    /** One job photo, to look at only. */
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor? {
        if (!allowed()) throw SecurityException("JobSite Quote shares its jobs with Field Brain only.")
        if (mode != "r") throw SecurityException("Photos can be read, not changed.")
        val ctx = context ?: throw FileNotFoundException()
        val ask = JobShare.route(uri.pathSegments) as? JobShare.Ask.Photo ?: throw FileNotFoundException()
        val path = db(ctx).query(JobShare.PHOTO_PATH_SQL, arrayOf<Any>(ask.photoId)).use { c -> if (c.moveToFirst()) c.getString(0) else null }
            ?: throw FileNotFoundException()
        val file = File(path).canonicalFile
        val roots = listOfNotNull(ctx.filesDir, ctx.cacheDir, ctx.getExternalFilesDir(null)).map { it.canonicalPath }
        if (!file.isFile || !JobShare.inside(file.path, roots)) throw FileNotFoundException()
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    /** Puts the items the owner ticked on a store page in the Price Book, and says what happened to them. */
    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        if (!allowed()) throw SecurityException("JobSite Quote takes prices from Field Brain only.")
        if (method != JobShare.ADD_PRICES) return null
        val ctx = context?.applicationContext ?: return null
        val found = runCatching { ScannedPrices.parse(extras?.getString(JobShare.ITEMS).orEmpty()) }.getOrDefault(emptyList())
        val changes = runBlocking {
            JobSiteRepository(ctx, JobSiteDatabase.getInstance(ctx), SettingsStore(ctx)).addScannedPrices(found, System.currentTimeMillis())
        }
        return Bundle().apply {
            putInt("added", changes.added)
            putInt("updated", changes.updated)
            putStringArrayList("unpriced", ArrayList(changes.unpriced))
            putStringArrayList("byMeasure", ArrayList(changes.byMeasure))
        }
    }

    override fun getType(uri: Uri): String? = when (JobShare.route(uri.pathSegments)) {
        is JobShare.Ask.Photo -> "image/jpeg"
        null -> null
        else -> "vnd.android.cursor.dir/vnd.jobsitequote.share"
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? = throw UnsupportedOperationException("Read-only")
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = throw UnsupportedOperationException("Read-only")
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = throw UnsupportedOperationException("Read-only")
}
