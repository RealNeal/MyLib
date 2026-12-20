package com.rn.library.ui.screens

import android.graphics.Typeface
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.rn.library.data.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class ReaderChapterTest {
    private val work = Work(id="a",title="Test",type=WorkType.BOOK,status=WorkStatus.READING)
    private val ranges = listOf(0 until 100,100 until 200,200 until 300)

    @Test fun sharedAnchorsAndServiceEntries() {
        val headings = listOf(ChapterHeading(0,"Обложка"),ChapterHeading(5,"Том 1"),
            ChapterHeading(5,"Глава 1",1),ChapterHeading(40,"Подзаголовок",2),
            ChapterHeading(105,"Глава 2",1),ChapterHeading(180,"Примечания"))
        assertEquals(listOf(5 until 105,105 until 180),chapterRanges(headings,200))
        assertTrue(chapterRanges(emptyList(),200).isEmpty())
    }

    @Test fun skippedTextDoesNotCountAndRereadsAreIdempotent() {
        val progress = ChapterProgress(work,ranges,null)
        progress.read(0,40)
        progress.read(90,100)
        assertNull(progress.updatedWork().progress)
        progress.read(200,300)
        val saved = progress.updatedWork()
        assertEquals(1.0,saved.progress!!,0.0)
        val restored = ChapterProgress(saved,ranges,progress.snapshot())
        restored.read(200,300)
        restored.read(35,100)
        restored.read(0,100)
        assertEquals(2.0,restored.updatedWork().progress!!,0.0)
    }

    @Test fun manualCountAndVolumeLimits() {
        val manual = work.copy(progress=1.0,bookChapters=2.0,chapters=1.0)
        val progress = ChapterProgress(manual,ranges,null)
        progress.read(0,100)
        assertEquals(manual,progress.updatedWork())
        progress.read(100,300)
        assertEquals(2.0,progress.updatedWork().progress!!,0.0)
        val manga = work.copy(type=WorkType.MANGA,activeUnitIndex=1,
            unitProgress=listOf(UnitProgress("1",4.0,5.0),UnitProgress("2",1.0,2.0)),progress=5.0)
        val updated = manga.withReadChapters(3)
        assertEquals(6.0,updated.progress!!,0.0)
        assertEquals(listOf(4.0,2.0),updated.unitProgress.map { it.completed })
    }

    @Test fun spreadAndSearchUseDifferentProgressPaths() = runBlocking {
        val cache = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir
        val file = File.createTempFile("chapters",".txt",cache)
        try {
            file.writeText("Глава 1\nОдин\nГлава 2\nДва\nГлава 3\nТри")
            val book = loadReaderBook(file,null)
            val metrics = ReaderMetrics(440,600,Typeface.DEFAULT,25f,1.3f,1f,.2f,true,false,true,spread=true)
            val table = NativeBookLayout(book,metrics).paginate()
            assertEquals(3,table.pages.size)
            val toc = book.contents.map { ChapterHeading(book.anchors.getValue(it.target),it.title) }
            val tracker = ChapterProgress(work,chapterRanges(toc,book.text.length),null)
            val cursor = ReadingCursor()
            cursor.table = table
            cursor.chapters = tracker
            cursor.visit(table.pages[2].start)
            cursor.finishReading()
            assertNull(tracker.updatedWork().progress)
            cursor.returnToText()
            cursor.go(2)
            assertEquals(2.0,tracker.updatedWork().progress!!,0.0)
            cursor.finishReading()
            assertEquals(3.0,tracker.updatedWork().progress!!,0.0)
        } finally { file.delete() }
    }
}
