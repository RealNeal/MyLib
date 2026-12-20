package com.rn.library.ui.screens

import android.graphics.Typeface
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.rn.library.data.ChapterEpub
import com.rn.library.data.loadReaderBook
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class ReaderFeaturesTest {
    private val cache get() = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir

    @Test fun combinedVolumesHaveIndependentContentsAndSharedText() {
        val first = File.createTempFile("first", ".txt", cache)
        val second = File.createTempFile("second", ".md", cache)
        val output = File.createTempFile("collection", ".epub", cache)
        try {
            first.writeText("Первый текст.")
            second.writeText("**Второй текст.**")
            ChapterEpub(output, "Том & главы") {}.use { epub ->
                epub.add(first, "Глава 2")
                epub.add(second, "Глава 10")
                epub.finish()
            }
            val combined = loadReaderBook(output, null)
            assertEquals(listOf("Глава 2", "Глава 10"), combined.contents.map { it.title })
            assertTrue(combined.text.contains("Первый текст."))
            val offset = combined.anchors.getValue(combined.contents.last().target)
            assertTrue(combined.text.substring(offset).startsWith("Второй текст."))
            assertTrue(combined.blocks.last().runs.any { it.style and 1 != 0 })
        } finally {
            first.delete()
            second.delete()
            output.delete()
        }
    }

    @Test fun oldNotesAndColoredRangesRoundTrip() {
        val old = readReaderNotes("""[{"id":"a","text":"old","location":"{}"}]""").single()
        assertEquals(-1,old.start)
        val notes = listOf(old,ReaderNote("b","","Место","{}","bookmark",4,10),
            ReaderNote("c","цитата","мысль","{}","underline",2,12,18))
        assertEquals(notes,readReaderNotes(writeReaderNotes(notes)))
    }

    @Test fun returnHistorySurvivesReflow() = runBlocking {
        val file = File.createTempFile("reader",".txt",cache)
        try {
            file.writeText("Начало абзаца. Конец абзаца.\n\n".repeat(150))
            val book = loadReaderBook(file,null)
            val metrics = ReaderMetrics(440,520,Typeface.DEFAULT,25f,1.3f,1f,.2f,true,false,false)
            val cursor = ReadingCursor()
            cursor.table = NativeBookLayout(book,metrics).paginate()
            cursor.moveTo(20)
            cursor.scrollPx = 15
            cursor.visit(1234)
            cursor.visit(3000)
            cursor.table = NativeBookLayout(book,metrics.copy(width=220,spread=true)).paginate()
            assertEquals(cursor.table!!.pageAt(1234), cursor.returnPage)
            cursor.returnToText()
            assertEquals(1234,cursor.offset)
            assertTrue(cursor.lastVisiblePage in cursor.page..cursor.page+1)
            cursor.returnToText()
            assertEquals(20,cursor.offset)
            assertEquals(15,cursor.scrollPx)
            assertFalse(cursor.canReturn)
        } finally { file.delete() }
    }

    @Test fun earlyTurnsAndPageCachePreserveTheReadingAnchor() = runBlocking {
        val dir = File(cache, "page-index-" + System.nanoTime()).apply { mkdirs() }
        val file = File(dir, "test.txt")
        try {
            file.writeText("Текст абзаца для проверки перелистывания.\n\n".repeat(900))
            val book = loadReaderBook(file, null)
            val metrics = ReaderMetrics(380, 500, Typeface.DEFAULT, 26f, 1.3f, 1f, .2f, true, false, false)
            val anchor = book.text.length / 2
            val window = NativeBookLayout(book, metrics).window(anchor)
            assertFalse(window.complete)
            val cursor = ReadingCursor()
            cursor.table = window
            cursor.moveTo(anchor)
            cursor.go(cursor.page + 1)
            assertTrue(cursor.offset > anchor)
            val saved = cursor.position.location
            val full = NativeBookLayout(book, metrics).paginate()
            val index = ReaderPageCache(dir, full.layout, "Roboto", "")
            index.write(full)
            val reopened = requireNotNull(index.read())
            assertEquals(full.pages.map { it.start }, reopened.pages.map { it.start })
            assertEquals(full.pages.map { it.slices }, reopened.pages.map { it.slices })
            assertEquals(cursor.offset, reopened.restore(saved, null))
            assertNull(ReaderPageCache(dir, full.layout, "Tinos", "").read())
            val changed = NativeBookLayout(book, metrics.copy(width = 320))
            assertNull(ReaderPageCache(dir, changed, "Roboto", "").read())
            File(dir, "recent-reader-pages.gz").writeBytes(byteArrayOf(1, 2))
            assertNull(index.read())
        } finally {
            dir.listFiles()?.forEach { it.delete() }
            dir.delete()
        }
    }
}
