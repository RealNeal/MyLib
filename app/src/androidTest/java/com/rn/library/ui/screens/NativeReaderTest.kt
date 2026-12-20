package com.rn.library.ui.screens

import android.graphics.Typeface
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.rn.library.data.loadReaderBook
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(AndroidJUnit4::class)
class NativeReaderTest {
    private val cache get() = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir
    private val metrics get() = ReaderMetrics(380,540,Typeface.DEFAULT,28f,1.3f,1f,.2f,true,false,true)

    @Test fun epubKeepsNestedTargetsAndPositionAfterReflow() = runBlocking {
        val file = File.createTempFile("reader",".epub",cache)
        try {
            ZipOutputStream(file.outputStream()).use { zip ->
                fun entry(name: String, data: String) {
                    zip.putNextEntry(ZipEntry(name))
                    zip.write(data.toByteArray())
                    zip.closeEntry()
                }
                entry("META-INF/container.xml","<container><rootfile full-path='OPS/book.opf'/></container>")
                entry("OPS/book.opf","""<package><manifest>
                    <item id="nav" properties="nav" href="toc.xhtml" media-type="application/xhtml+xml"/>
                    <item id="chapter" href="chapter.xhtml" media-type="application/xhtml+xml"/>
                    </manifest><spine><itemref idref="chapter"/></spine></package>""")
                entry("OPS/toc.xhtml","""<html><body><nav role="doc-toc"><ol>
                    <li><a href="chapter.xhtml">Книга</a><ol><li><a href="chapter.xhtml#part">Часть</a></li></ol></li>
                    </ol></nav></body></html>""")
                entry("OPS/chapter.xhtml","<html><body><p>"+"Пример текста. ".repeat(600)+
                    "</p><h2 id='part'>Часть</h2><p>Белая</p><p>ночь</p><img src='a.jpg'/>"+
                    "<p>Продолжение</p></body></html>")
            }
            val book = loadReaderBook(file,null)
            assertEquals(listOf(0,1),book.contents.map { it.depth })
            assertEquals(1,book.illustrations.size)
            val table = NativeBookLayout(book,metrics).paginate()
            assertTrue(table.pages.zipWithNext().all { it.first.start < it.second.start })
            val hit = table.search("белая ночь",60).items.single()
            assertEquals(table.targets.getValue(book.contents[1].target)+1,hit.page)
            val newTable = NativeBookLayout(book,metrics.copy(size=46f)).paginate()
            assertEquals(hit.start,newTable.restore(table.location(hit.start),null))
            assertTrue(newTable.pages.size > table.pages.size)
        } finally { file.delete() }
    }

    @Test fun fb2SeparatesNotesAndMainText() {
        val file = File.createTempFile("reader",".fb2",cache)
        try {
            file.writeText("""<FictionBook><body><section><title><p>Глава</p></title>
                <p>Начало <emphasis>книги</emphasis><a href="#n">1</a></p>
                <section><title><p>Подглава</p></title><p>Текст</p></section></section></body>
                <body name="notes"><section id="n"><p>Сноска</p></section></body></FictionBook>""")
            val book = loadReaderBook(file,null)
            assertEquals(listOf(0,1),book.contents.map { it.depth })
            assertTrue(book.text.contains("Начало книги"))
            assertFalse(book.text.contains("Сноска"))
            val target = book.blocks.flatMap { it.runs }.mapNotNull { it.link }.single()
            assertEquals("Сноска",book.footnotes[target])
        } finally { file.delete() }
    }

    @Test fun fixedPagesKeepFirstPageEvenWhenCoverExists() = runBlocking {
        val file = File.createTempFile("reader",".cbz",cache)
        try {
            ZipOutputStream(file.outputStream()).use { zip ->
                for (i in 1..3) {
                    zip.putNextEntry(ZipEntry("$i.jpg"))
                    zip.write(byteArrayOf(1,2))
                    zip.closeEntry()
                }
            }
            val book = loadReaderBook(file,byteArrayOf(3))
            val table = NativeBookLayout(book,metrics).paginate()
            assertEquals(3,table.pages.size)
            assertEquals("page-0",table.pages.first().image?.id)
            assertFalse(table.search("test",60).hasText)
        } finally { file.delete() }
    }
}
