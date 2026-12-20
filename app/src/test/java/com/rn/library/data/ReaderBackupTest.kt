package com.rn.library.data

import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ReaderBackupTest {
    @get:Rule val folder = TemporaryFolder()

    private val card = Work(
        id = "book", title = "Часть 1", type = WorkType.BOOK, status = WorkStatus.READING,
        readerLocation = """{"offset":100}""", readerProgress = .25f
    )

    @Test fun internalMarkdownRestoresIntoPrivateStorageAndDoesNotBecomeASecondCard() {
        val source = folder.newFolder("source")
        val original = File(source, "reader_files/book.md").apply {
            parentFile!!.mkdirs()
            writeText("# Начало")
        }
        val export = folder.newFolder("export")
        val name = requireNotNull(ReaderBackup(source).export(card.copy(readerFilePath = original.path), LocalBackupDirectory(export)))
        assertTrue(name.endsWith(".md.reader"))
        val destination = folder.newFolder("destination")
        val backup = ReaderBackup(destination)
        var restored: Work? = null
        assertTrue(backup.restore(card, null, name, { File(export, it).inputStream() }) {
            restored = it
            true
        })
        val file = File(requireNotNull(restored?.readerFilePath))
        assertEquals(File(destination, "reader_files"), file.parentFile)
        assertEquals(original.readText(), file.readText())
        assertEquals(card.readerLocation, restored?.readerLocation)
        assertTrue(backup.restore(card, restored, name, { error("Duplicate copy") }) { it == restored })
    }

    @Test fun externalFilesAreSkippedAndOldCardsKeepTheExistingAttachment() {
        val backup = ReaderBackup(folder.root)
        val external = card.copy(readerFilePath = "/external/book.epub", readerStorage = ReaderStorage.EXTERNAL)
        val export = folder.newFolder("export")
        assertNull(backup.export(external, LocalBackupDirectory(export)))
        assertTrue(export.listFiles()!!.isEmpty())
        assertTrue(backup.restore(card, external, null, { error("No attachment expected") }) { it == external })
    }

    @Test fun invalidPathsCorruptionAndSaveFailureLeaveNoFiles() {
        val backup = ReaderBackup(folder.root)
        val original = folder.newFile("reader.md").apply { writeText("original") }
        val privateDir = folder.newFolder("reader_files")
        val copy = original.copyTo(File(privateDir, "chapter.md"))
        val name = requireNotNull(backup.export(card.copy(readerFilePath = copy.path), LocalBackupDirectory(folder.newFolder("export"))))
        assertTrue(runCatching {
            backup.restore(card, null, "../$name", { original.inputStream() }) { true }
        }.exceptionOrNull() is IllegalArgumentException)
        assertTrue(runCatching {
            backup.restore(card, null, name, { "modified".byteInputStream() }) { true }
        }.exceptionOrNull() is IllegalStateException)
        assertFalse(backup.restore(card, null, name, { original.inputStream() }) { false })
        assertEquals(listOf(copy), privateDir.listFiles()!!.toList())
    }
}
