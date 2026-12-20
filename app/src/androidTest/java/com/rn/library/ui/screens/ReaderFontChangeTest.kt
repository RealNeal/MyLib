package com.rn.library.ui.screens

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.rn.library.data.loadReaderBook
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Rule
import org.junit.Test

class ReaderFontChangeTest {
    @get:Rule val compose = createComposeRule()

    @Test fun changingAndRestoringTheFontReflowsCyrillicWithoutMovingTheAnchor() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = File.createTempFile("reader-font", ".txt", context.cacheDir)
        try {
            val phrase = "Прогулка по старому городу"
            file.writeText(("$phrase. Тени длиннее, чем утром.\n\n").repeat(120))
            val session = ReaderSession.open(file, null) { loadReaderBook(file, null) }
            val cursor = ReadingCursor()
            val settings = mutableStateOf(ReaderAppearance("light", "Roboto", 18f, 1.2f, 12f, -1f,
                "auto", "none", "normal", false, false, false, ReaderExtras()))
            val reading = mutableStateOf(false)
            compose.setContent {
                val appearance = settings.value
                ReaderViewport(file, session, cursor, null, null, appearance, Color.White, Color.Black,
                    active = reading.value, faces = rememberReaderFonts(session, appearance.font, null, ""),
                    onMenu = {}, onFootnote = {}, onSelect = {}, notes = emptyList(), onMark = {},
                    onImage = {}, onFailure = { error("Layout failed") })
            }
            fun measure(name: String): Float {
                compose.runOnIdle { settings.value = settings.value.copy(font = name) }
                compose.waitUntil(15_000) {
                    val table = cursor.table
                    table?.complete == true && table.layout.metrics.fontName == name
                }
                return compose.runOnIdle {
                    requireNotNull(cursor.table).layout.paragraph(0).paint.measureText(phrase)
                }
            }
            val first = measure("Roboto")
            val anchor = compose.runOnIdle {
                cursor.moveTo(session.book.text.length / 2)
                cursor.offset
            }
            assertNotEquals(first, measure("Droid Serif"), .01f)
            assertEquals(anchor, compose.runOnIdle { cursor.offset })
            assertEquals(first, measure("Roboto"), .01f)
            assertEquals(anchor, compose.runOnIdle { cursor.offset })

            // Adjust while the panel is open, then close it before the full reflow.
            val original = compose.runOnIdle { requireNotNull(cursor.table).layout.metrics }
            compose.runOnIdle { settings.value = settings.value.copy(size = 12f, spacing = 1.6f, hyphenation = true) }
            compose.waitUntil(15_000) {
                val m = cursor.table?.layout?.metrics
                m != null && m.size < original.size && m.spacing == 1.6f && m.hyphenate
            }
            compose.runOnIdle {
                assertEquals(anchor, cursor.offset)
                settings.value = settings.value.copy(margin = 28f, spacing = 1.4f, hyphenation = false)
                reading.value = true
            }
            compose.waitUntil(15_000) {
                val table = cursor.table
                table?.complete == true && table.layout.metrics.let { m ->
                    m.width < original.width && m.size < original.size && m.spacing == 1.4f && !m.hyphenate
                }
            }
            assertEquals(anchor, compose.runOnIdle { cursor.offset })
        } finally {
            file.delete()
        }
    }
}
