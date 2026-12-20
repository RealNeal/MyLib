package com.rn.library.data

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import android.webkit.MimeTypeMap
import java.io.File
import java.io.OutputStream

/** Stream backup entries to Downloads, or to a fresh folder picked via SAF. */
internal interface BackupDirectory {
    fun child(name: String): BackupDirectory
    fun write(name: String, body: (OutputStream) -> Unit)
    fun existing(name: String): File? = null
}

internal class LocalBackupDirectory(private val folder: File) : BackupDirectory {
    init { check(folder.mkdirs() || folder.isDirectory) }

    override fun child(name: String) = LocalBackupDirectory(File(folder, name))
    override fun existing(name: String) = File(folder, name).takeIf { it.isFile }
    override fun write(name: String, body: (OutputStream) -> Unit) {
        require(File(name).name == name)
        val temp = File.createTempFile("backup-", ".part", folder)
        try {
            temp.outputStream().buffered().use(body)
            check(temp.renameTo(File(folder, name)))
        } finally {
            temp.delete()
        }
    }
}

internal class TreeBackupDirectory(private val resolver: ContentResolver, private val directory: Uri) : BackupDirectory {
    private val attachments = mutableSetOf<String>()

    override fun child(name: String): TreeBackupDirectory {
        val uri = checkNotNull(DocumentsContract.createDocument(resolver, directory,
            DocumentsContract.Document.MIME_TYPE_DIR, name))
        return TreeBackupDirectory(resolver, uri)
    }

    override fun write(name: String, body: (OutputStream) -> Unit) {
        if (name in attachments) return
        val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.').lowercase())
            ?: "application/octet-stream"
        val uri = checkNotNull(DocumentsContract.createDocument(resolver, directory, mime, name))
        try {
            val column = DocumentsContract.Document.COLUMN_DISPLAY_NAME
            val actual = resolver.query(uri, arrayOf(column), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0) else null
            }
            check(actual == name) { "Не удалось сохранить имя файла $name" }
            checkNotNull(resolver.openOutputStream(uri)).buffered().use(body)
            if (name.endsWith(".reader")) attachments += name
        } catch (error: Exception) {
            runCatching { DocumentsContract.deleteDocument(resolver, uri) }.onFailure { error.addSuppressed(it) }
            throw error
        }
    }
}
