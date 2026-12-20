package com.rn.library.data

import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.UUID

/** A sibling of the Markdown card. The suffix keeps Markdown books out of the card scan. */
internal class ReaderBackup(private val filesDir: File) {
    private val readerDir = File(filesDir, "reader_files")
    private val legacyDir = File(filesDir, "imported_books")
    private val namePattern = Regex("([a-f0-9]{64})[.]([a-z0-9]{1,12})[.]reader")

    fun legacyFile(work: Work): File? = work.link?.takeIf {
        work.type == WorkType.BOOK && it.startsWith(legacyDir.absolutePath + File.separator)
    }?.let { File(it).canonicalFile }?.takeIf { it.parentFile == legacyDir.canonicalFile && it.isFile }

    fun export(work: Work, directory: BackupDirectory): String? {
        if (work.readerStorage != ReaderStorage.INTERNAL) return null
        val source = work.readerFilePath?.takeIf { it.isNotBlank() }?.let { File(it).canonicalFile }
            ?: legacyFile(work) ?: return null
        require(source.parentFile == readerDir.canonicalFile || source.parentFile == legacyDir.canonicalFile)
        require(source.isFile && source.length() > 0) { "Файл читалки недоступен: ${work.title}" }
        val suffix = source.extension.lowercase()
        require(suffix in readerExtensions)
        val hash = source.inputStream().use { transfer(it) }
        val name = "$hash.$suffix.reader"
        val existing = directory.existing(name)
        if (existing != null && source.length() == existing.length() && existing.inputStream().use { transfer(it) } == hash)
            return name
        directory.write(name) { output ->
            val copied = source.inputStream().use { transfer(it, output) }
            check(copied == hash) { "Файл читалки изменился во время экспорта" }
        }
        return name
    }

    /** Never trust a path from a card. Resolve only the validated sibling, and
     * only publish a complete file after verifying its contents. */
    fun restore(work: Work, previous: Work?, name: String?, open: (String) -> InputStream?,
                save: (Work) -> Boolean): Boolean {
        if (name == null) {
            // Old backups and external cards have no payload. Keep an existing local attachment.
            return save(if (previous?.readerFilePath == null) work else work.copy(
                readerFilePath = previous.readerFilePath, readerStorage = previous.readerStorage,
                readerLocation = previous.readerLocation, readerProgress = previous.readerProgress
            ))
        }
        val match = requireNotNull(namePattern.matchEntire(name)) { "Некорректное имя файла читалки" }
        val (hash, suffix) = match.destructured
        require(suffix in readerExtensions && work.readerStorage == ReaderStorage.INTERNAL)
        val old = previous?.readerFilePath?.let { File(it).canonicalFile }
        if (old != null && old.parentFile == readerDir.canonicalFile && old.isFile &&
            old.extension.equals(suffix, true) && old.inputStream().use { transfer(it) } == hash)
            return save(work.copy(readerFilePath = old.absolutePath))

        check(readerDir.mkdirs() || readerDir.isDirectory)
        val target = File(readerDir, "${UUID.randomUUID()}_restored.$suffix")
        var saved = false
        try {
            val actual = checkNotNull(open(name)) { "Нет вложения читалки: $name" }.use { input ->
                target.outputStream().use { transfer(input, it, readerDir) }
            }
            check(actual == hash && target.length() > 0) { "Повреждён файл читалки" }
            saved = save(work.copy(readerFilePath = target.absolutePath))
            return saved
        } finally {
            if (!saved) target.delete()
        }
    }

    private fun transfer(input: InputStream, output: OutputStream? = null, folder: File? = null): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(64 * 1024)
        var budget = 0L
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            if (folder != null && budget < n) {
                budget = (folder.usableSpace - 16L * 1024 * 1024).coerceAtMost(8L * 1024 * 1024)
                check(budget >= n) { "Недостаточно места для файла читалки" }
            }
            budget -= n
            output?.write(buffer, 0, n)
            digest.update(buffer, 0, n)
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}

internal val readerExtensions = setOf("epub", "txt", "cbz", "fb2", "pdf", "html", "htm", "md", "markdown", "zip")
