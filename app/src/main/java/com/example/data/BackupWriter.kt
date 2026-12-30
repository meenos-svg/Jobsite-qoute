package com.example.data

import android.content.Context
import android.util.Base64
import com.example.domain.BackupData
import com.example.domain.BackupFile
import com.example.domain.BackupSource
import com.example.domain.JobBackup
import com.example.domain.ProposalExporter
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

data class BackupResult(val jobs: Int, val copied: Int, val alreadyThere: Int, val notCopied: List<String>)

/** Copies of the PDFs that went out, kept on the phone so a backup has exactly what the client got. */
object SentCopies {
    private fun root(context: Context) = File(context.filesDir, "sent_copies")

    /** [kind] is "Quote" or "Invoice INV-1". Never gets in the way of sending. */
    fun keep(context: Context, jobId: Long, kind: String, pdf: File) {
        runCatching {
            val time = java.text.SimpleDateFormat("yyyy-MM-dd HHmmss", java.util.Locale.US).format(java.util.Date())
            val dir = File(root(context), jobId.toString()).apply { mkdirs() }
            pdf.copyTo(File(dir, "${JobBackup.safeName(kind)} sent $time.pdf"), overwrite = true)
        }
    }

    fun all(context: Context): Map<Long, List<File>> = root(context).listFiles().orEmpty()
        .mapNotNull { dir -> dir.name.toLongOrNull()?.let { it to dir.listFiles().orEmpty().sortedBy(File::getName) } }.toMap()

    fun clearAll(context: Context) { root(context).deleteRecursively() }
}

/** When the last whole backup finished. */
class BackupHistory(context: Context) {
    private val prefs = context.getSharedPreferences("job_backup", Context.MODE_PRIVATE)
    var lastMs: Long
        get() = prefs.getLong("last_ms", 0L)
        set(v) = prefs.edit().putLong("last_ms", v).apply()
    /** The folder picked last time, so the phone opens there again. */
    var lastFolder: String
        get() = prefs.getString("last_folder", "").orEmpty()
        set(v) = prefs.edit().putString("last_folder", v).apply()
    fun clearAll() = prefs.edit().clear().apply()
}

/**
 * Writes the whole backup. A picture that can't be read is listed and skipped. A drive that can't be written to stops
 * it, because a backup that looks finished and isn't is worse than none.
 */
class BackupWriter(private val copyDatabase: (java.io.OutputStream) -> Unit) {

    /** A picture was there, but only the small preview of it. */
    private class SmallOnly(val stream: InputStream)

    suspend fun write(data: BackupData, sink: BackupSink, nowMs: Long, warnings: List<String> = emptyList(), onProgress: (Int, Int) -> Unit = { _, _ -> }): BackupResult {
        val files = JobBackup.files(data, nowMs)
        val renamed = data.realJobs.map(JobBackup::jobFolder).mapNotNull { f -> sink.existingJobFolder(f)?.let { f.name to it } }.toMap()
        val missing = warnings.toMutableList()
        var copied = 0
        var skipped = 0
        files.forEachIndexed { i, file ->
            currentCoroutineContext().ensureActive()
            val folders = file.folders.map { renamed[it] ?: it }
            if (file.once && sink.has(folders, file.name)) skipped++
            else if (writeOne(file, folders, sink, missing)) copied++
            onProgress(i + 1, files.size)
        }
        val noPicture = data.receipts.count { it.photoPath.isBlank() }
        if (noPicture > 0) missing += "$noPicture receipt${if (noPicture == 1) " has" else "s have"} no picture on this phone. Receipt pictures stay on the phone that took them."
        sink.write(emptyList(), "READ ME.txt") { it.write(JobBackup.readMe(data.settings.contractorCompany, nowMs, data.realJobs.size, missing).toByteArray()) }
        return BackupResult(data.realJobs.size, copied, skipped, missing)
    }

    private fun writeOne(file: BackupFile, folders: List<String>, sink: BackupSink, missing: MutableList<String>): Boolean {
        val where = (folders.drop(1) + file.name).joinToString(" / ")
        when (val from = file.source) {
            is BackupSource.Text -> sink.write(folders, file.name) { it.write(from.text.toByteArray()) }
            is BackupSource.Database -> sink.write(folders, file.name, copyDatabase)
            is BackupSource.QuotePdf -> {
                // Drawn before the file is made, so a quote that can't be drawn doesn't leave an empty one
                val pdf = runCatching {
                    val doc = ProposalExporter.renderPdfDocument(from.job, from.calc, from.rates, groupedView = false, changeOrdersSummary = from.changes, contact = from.contact, dateMs = from.dateMs)
                    try { java.io.ByteArrayOutputStream().also(doc::writeTo).toByteArray() } finally { doc.close() }
                }.onFailure { android.util.Log.w("JobBackup", "Quote PDF for $where", it) }.getOrNull() ?: run { missing += "$where: the PDF couldn't be made. Its items are in Quote items.csv."; return false }
                sink.write(folders, file.name) { it.write(pdf) }
            }
            is BackupSource.Copy -> {
                val (stream, small) = when (val s = open(from)) {
                    null -> { missing += "$where: not on this phone"; return false }
                    is SmallOnly -> s.stream to true
                    else -> s as InputStream to false
                }
                // The small one gets another name, so the full picture is still looked for next time
                val name = if (small) file.name.removeSuffix(".jpg") + " small.jpg" else file.name
                if (small) missing += "$where: only a small copy"
                stream.use { input -> sink.write(folders, name) { input.copyTo(it) } }
            }
        }
        return true
    }

    private fun open(from: BackupSource.Copy): Any? {
        from.file?.takeIf { it.length() > 0L }?.let { f -> runCatching { f.inputStream() }.getOrNull()?.let { return it } }
        if (from.url.startsWith("https://")) download(from.url)?.let { return ByteArrayInputStream(it) }
        if (from.small.isBlank()) return null
        return runCatching { Base64.decode(from.small.substringAfter("base64,"), Base64.DEFAULT) }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { SmallOnly(ByteArrayInputStream(it)) }
    }

    private fun download(url: String): ByteArray? = runCatching {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply { connectTimeout = 10_000; readTimeout = 20_000 }
        try { if (conn.responseCode in 200..299) conn.inputStream.use { it.readBytes() }.takeIf { it.isNotEmpty() } else null } finally { conn.disconnect() }
    }.getOrNull()
}
