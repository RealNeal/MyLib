package com.rn.library.data

import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/** Disk-backed, bounded import. All temporary names are generated, never archive paths. */
internal class MangaArchiveBuilder(
    private val staging: File,
    private val checkCancelled: () -> Unit = {},
    private val report: (String) -> Unit = {}
) {
    private data class Page(val path: String, val file: File, val digest: String)
    private val pages = ArrayList<Page>()
    private var bytes = 0L
    private var entries = 0
    private var serial = 0
    private val images = setOf("jpg", "jpeg", "png", "webp", "gif")
    val pageCount: Int get() = pages.size
    var duplicateChapters = 0
        private set

    init { check(staging.mkdirs() || staging.isDirectory) }

    fun add(path: String, input: () -> InputStream) = add(path, input, 0)

    private fun copy(input: InputStream, target: File, limit: Long, crc: CRC32? = null): String {
        val digest = MessageDigest.getInstance("SHA-256")
        var size = 0L
        target.outputStream().buffered().use { out ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                checkCancelled()
                val count = input.read(buffer)
                if (count < 0) break
                size += count
                bytes += count
                require(size <= limit && bytes <= 8L * 1024 * 1024 * 1024) { "Превышен допустимый размер импорта" }
                check(target.parentFile!!.usableSpace > buffer.size + 16L * 1024 * 1024) { "Недостаточно свободного места" }
                out.write(buffer, 0, count)
                digest.update(buffer, 0, count)
                crc?.update(buffer, 0, count)
            }
        }
        require(size > 0) { "Пустой файл: ${target.name}" }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun add(name: String, input: () -> InputStream, depth: Int, expectedCrc: Long = -1, expectedSize: Long = -1) {
        checkCancelled()
        require(++entries <= 50_000) { "Слишком много файлов" }
        val path = safeArchivePath(name)
        val extension = path.substringAfterLast('.', "").lowercase()
        if (path.split('/').any { it.startsWith('.') || it == "__MACOSX" }) return
        if (extension !in images && extension !in setOf("zip", "cbz")) return
        require(depth <= 4) { "Слишком много вложенных архивов" }
        report("Чтение: $path")
        val local = File(staging, "source-${serial++}.$extension")
        val crc = CRC32()
        val hash = input().use { copy(it, local, if (extension in images) 128L * 1024 * 1024 else 4L * 1024 * 1024 * 1024, crc) }
        require(expectedCrc < 0 || crc.value == expectedCrc) { "Повреждён файл: $path (CRC)" }
        require(expectedSize < 0 || local.length() == expectedSize) { "Неполный файл: $path" }
        if (extension in images) pages += Page(path, local, hash)
        else {
            try {
                ZipFile(local).use { zip ->
                    val iterator = zip.entries()
                    var archiveEntries = 0
                    while (iterator.hasMoreElements()) {
                        checkCancelled()
                        require(++archiveEntries <= 50_000) { "Слишком много записей в архиве" }
                        val entry = iterator.nextElement()
                        val child = safeArchivePath(entry.name)
                        if (!entry.isDirectory) add(path.substringBeforeLast('.') + "/" + child,
                            { zip.getInputStream(entry) }, depth + 1, entry.crc, entry.size)
                    }
                }
            } finally { local.delete() }
        }
    }

    fun write(destination: File): Int {
        require(pages.isNotEmpty()) { "Не найдены изображения JPG, PNG, WEBP или GIF" }
        val groups = pages.groupBy { it.path.substringBeforeLast('/', "Глава 1") }
            .toSortedMap(naturalOrder)
        val fingerprints = HashSet<String>()
        val chapters = groups.mapNotNull { (name, items) ->
            val sorted = items.sortedWith(compareBy(naturalOrder) { it.path })
            val fingerprint = sorted.joinToString(":") { it.digest }
            if (!fingerprints.add(fingerprint)) { duplicateChapters++; null } else name to sorted
        }
        var pageIndex = 0
        val totalPages = chapters.sumOf { it.second.size }
        val bookmarks = StringBuilder()
        try {
            ZipOutputStream(destination.outputStream().buffered()).use { zip ->
                zip.setLevel(0) // JPEG/WebP are already compressed.
                chapters.forEachIndexed { chapter, (name, items) ->
                    val title = name.substringAfterLast('/').xmlEscaped()
                    bookmarks.append("<Page Image=\"").append(pageIndex).append("\" Bookmark=\"").append(title).append("\"/>")
                    items.forEachIndexed { page, item ->
                        checkCancelled()
                        report("Запись: ${pageIndex + 1}/$totalPages")
                        check(destination.parentFile!!.usableSpace > item.file.length() + 16L * 1024 * 1024) { "Недостаточно свободного места" }
                        zip.putNextEntry(ZipEntry("${chapter.toString().padStart(6, '0')}/${page.toString().padStart(6, '0')}.${item.file.extension}"))
                        item.file.inputStream().use { input ->
                            val buffer = ByteArray(64 * 1024)
                            while (true) {
                                checkCancelled()
                                val count = input.read(buffer)
                                if (count < 0) break
                                zip.write(buffer, 0, count)
                            }
                        }
                        zip.closeEntry()
                        pageIndex++
                    }
                }
                zip.putNextEntry(ZipEntry("ComicInfo.xml"))
                zip.write(("<?xml version=\"1.0\" encoding=\"UTF-8\"?><ComicInfo><Pages>$bookmarks</Pages></ComicInfo>").toByteArray())
                zip.closeEntry()
            }
            return chapters.size
        } catch (error: Throwable) {
            destination.delete()
            throw error
        }
    }
}

internal fun String.xmlEscaped() = replace("&", "&amp;").replace("<", "&lt;")
    .replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&apos;")
