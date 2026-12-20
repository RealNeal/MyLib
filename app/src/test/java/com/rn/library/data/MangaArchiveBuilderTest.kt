package com.rn.library.data

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.CancellationException
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

class MangaArchiveBuilderTest {
    @get:Rule val temp = TemporaryFolder()
    private fun archive(vararg entries: Pair<String, ByteArray>): ByteArray = ByteArrayOutputStream().also { out ->
        ZipOutputStream(out).use { zip -> entries.forEach { (name, data) ->
            zip.putNextEntry(ZipEntry(name)); zip.write(data); zip.closeEntry()
        } }
    }.toByteArray()
    private fun bytes(value: String) = value.toByteArray()
    private fun stage() = temp.newFolder()
    private fun target() = File(temp.root, "${System.nanoTime()}.cbz")

    @Test fun sortsNumbersWithoutOverflow() {
        val names = listOf("Глава 11", "Глава 2", "Глава 10", "Глава 1", "Глава 999999999999999999999999")
        assertEquals(listOf("Глава 1", "Глава 2", "Глава 10", "Глава 11", "Глава 999999999999999999999999"), names.sortedWith(naturalOrder))
    }

    @Test fun nestedFoldersAndImagesAreNaturallySortedWithBookmarks() {
        val builder = MangaArchiveBuilder(stage())
        val input = archive("Манга/Глава 10/2.jpg" to bytes("ten-two"), "Манга/Глава 2/10.jpg" to bytes("two-ten"),
            "Манга/Глава 2/2.jpg" to bytes("two-two"), "Манга/Глава 1/1.jpg" to bytes("one"))
        builder.add("manga.zip") { input.inputStream() }
        val result = target()
        assertEquals(3, builder.write(result))
        ZipFile(result).use { zip ->
            val pages = zip.entries().asSequence().filter { it.name.endsWith("jpg") }.toList()
            assertEquals(listOf("one", "two-two", "two-ten", "ten-two"), pages.map { zip.getInputStream(it).bufferedReader().use { r -> r.readText() } })
            val toc = zip.getInputStream(zip.getEntry("ComicInfo.xml")).bufferedReader().use { it.readText() }
            assertTrue(toc.contains("Image=\"1\" Bookmark=\"Глава 2\""))
            assertTrue(toc.contains("Image=\"3\" Bookmark=\"Глава 10\""))
        }
    }

    @Test fun multipleArchivesAndNestedChapterArchivesSkipIdenticalChapters() {
        val builder = MangaArchiveBuilder(stage())
        val chapter = archive("1.png" to bytes("page-one"), "2.png" to bytes("page-two"))
        builder.add("Глава 1.cbz") { chapter.inputStream() }
        builder.add("collection.zip") { archive("duplicate.cbz" to chapter, "Глава 2.zip" to archive("1.jpg" to bytes("other"))).inputStream() }
        assertEquals(2, builder.write(target()))
        assertEquals(1, builder.duplicateChapters)
    }

    @Test fun folderAndSingleImageSourcesWorkWithoutArchives() {
        val builder = MangaArchiveBuilder(stage())
        builder.add("Title/Chapter 1/001.jpg") { bytes("one").inputStream() }
        builder.add("Title/Chapter 2/001.jpg") { bytes("two").inputStream() }
        assertEquals(2, builder.write(target()))
    }

    @Test fun traversalAndAbsoluteNamesAreRejected() {
        listOf("../evil.jpg", "C:/evil.jpg", "/evil.jpg", "safe/../../evil.jpg", "safe\\..\\evil.jpg").forEach { path ->
            val builder = MangaArchiveBuilder(stage())
            assertThrows(IllegalArgumentException::class.java) {
                builder.add("test.zip") { archive(path to bytes("bad")).inputStream() }
            }
        }
    }

    @Test fun corruptZipFailsAndDoesNotProducePublication() {
        val builder = MangaArchiveBuilder(stage())
        assertThrows(java.util.zip.ZipException::class.java) { builder.add("broken.zip") { bytes("not zip").inputStream() } }
    }

    @Test fun crcDamageIsRejected() {
        val data = archive("1.jpg" to bytes("content"))
        // Corrupt the central directory CRC, retaining a structurally readable ZIP.
        val index = (0 until data.size - 4).first { data[it] == 0x50.toByte() && data[it+1] == 0x4b.toByte() && data[it+2] == 1.toByte() && data[it+3] == 2.toByte() }
        data[index+16] = (data[index+16].toInt() xor 1).toByte()
        assertThrows(IllegalArgumentException::class.java) { MangaArchiveBuilder(stage()).add("damaged.cbz") { data.inputStream() } }
    }

    @Test fun cancellationRemovesIncompleteOutput() {
        var cancel = false
        val builder = MangaArchiveBuilder(stage(), { if (cancel) throw CancellationException() })
        builder.add("1.jpg") { bytes("one").inputStream() }
        val output = target()
        cancel = true
        assertThrows(CancellationException::class.java) { builder.write(output) }
        assertFalse(output.exists())
    }

    @Test fun unknownFilesCannotCreateEmptyPublication() {
        val builder = MangaArchiveBuilder(stage())
        builder.add("readme.txt") { bytes("notes").inputStream() }
        assertThrows(IllegalArgumentException::class.java) { builder.write(target()) }
    }
}
