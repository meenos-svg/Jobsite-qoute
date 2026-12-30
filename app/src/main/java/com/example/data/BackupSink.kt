package com.example.data

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import com.example.domain.JobBackup
import com.example.domain.JobFolder
import java.io.Closeable
import java.io.FilterOutputStream
import java.io.IOException
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Where a backup gets written. Folders are the ones under Job Quotes. */
interface BackupSink : Closeable {
    /** What the job's folder is already called here, or null when there isn't one yet. */
    fun existingJobFolder(folder: JobFolder): String? = null
    /** True when the file is already here with something in it. */
    fun has(folders: List<String>, name: String): Boolean = false
    fun write(folders: List<String>, name: String, fill: (OutputStream) -> Unit)
}

class ZipSink(out: OutputStream) : BackupSink {
    private val zip = ZipOutputStream(out.buffered())
    private val used = mutableSetOf<String>()

    override fun write(folders: List<String>, name: String, fill: (OutputStream) -> Unit) {
        val path = (listOf(JobBackup.ROOT) + folders + name).joinToString("/")
        if (!used.add(path)) return
        zip.putNextEntry(ZipEntry(path))
        fill(object : FilterOutputStream(zip) {
            override fun write(b: ByteArray, off: Int, len: Int) = zip.write(b, off, len)
            override fun close() = Unit
        })
        zip.closeEntry()
    }

    override fun close() = zip.close()
}

/** Straight into a folder picked on the phone, such as a hard drive plugged into it. */
class FolderSink(private val resolver: ContentResolver, private val tree: Uri) : BackupSink {
    private class Child(val id: String, val isFolder: Boolean, val size: Long)
    private val listed = mutableMapOf<String, MutableMap<String, Child>>()

    private val root: String = DocumentsContract.getTreeDocumentId(tree).let { picked ->
        if (nameOf(picked).equals(JobBackup.ROOT, ignoreCase = true)) picked else folder(picked, JobBackup.ROOT)
    }

    private fun nameOf(id: String): String =
        resolver.query(DocumentsContract.buildDocumentUriUsingTree(tree, id), arrayOf(Document.COLUMN_DISPLAY_NAME), null, null, null)
            ?.use { if (it.moveToFirst()) it.getString(0) else null } ?: throw IOException("Can't open that folder")

    private fun children(id: String): MutableMap<String, Child> = listed.getOrPut(id) {
        val columns = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE, Document.COLUMN_SIZE)
        val found = mutableMapOf<String, Child>()
        resolver.query(DocumentsContract.buildChildDocumentsUriUsingTree(tree, id), columns, null, null, null)?.use {
            while (it.moveToNext()) found[it.getString(1).orEmpty().lowercase()] = Child(it.getString(0), it.getString(2) == Document.MIME_TYPE_DIR, it.getLong(3))
        } ?: throw IOException("Can't read the folder")
        found
    }

    private fun create(parent: String, name: String, mime: String): String =
        DocumentsContract.createDocument(resolver, DocumentsContract.buildDocumentUriUsingTree(tree, parent), mime, name)
            ?.let(DocumentsContract::getDocumentId) ?: throw IOException("Can't write to that folder")

    private fun folder(parent: String, name: String): String {
        children(parent)[name.lowercase()]?.takeIf { it.isFolder }?.let { return it.id }
        val id = create(parent, name, Document.MIME_TYPE_DIR)
        children(parent)[name.lowercase()] = Child(id, true, 0L)
        listed[id] = mutableMapOf()
        return id
    }

    private fun open(folders: List<String>) = folders.fold(root) { id, name -> folder(id, name) }

    override fun existingJobFolder(folder: JobFolder): String? {
        val jobs = children(root)[JobBackup.JOBS.lowercase()]?.takeIf { it.isFolder } ?: return null
        val id = children(jobs.id).entries.firstOrNull { it.value.isFolder && folder.isSameJob(it.key) }?.value?.id ?: return null
        return nameOf(id)
    }

    override fun has(folders: List<String>, name: String): Boolean = (children(open(folders))[name.lowercase()]?.size ?: 0L) > 0L

    override fun write(folders: List<String>, name: String, fill: (OutputStream) -> Unit) {
        val parent = open(folders)
        val id = children(parent)[name.lowercase()]?.id
            // Not told what kind of file it is, the phone leaves the name alone instead of adding its own ending
            ?: create(parent, name, "application/octet-stream")
        val out = resolver.openOutputStream(DocumentsContract.buildDocumentUriUsingTree(tree, id), "wt") ?: throw IOException("Can't write $name")
        out.use(fill)
        children(parent)[name.lowercase()] = Child(id, false, 1L)
    }

    override fun close() = Unit
}
