package com.rn.library.ui.screens

import android.os.Build
import android.util.AtomicFile
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.util.Locale
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/** One replaceable index in the app cache. Never writes book text or images. */
internal class ReaderPageCache(
    directory: File, private val engine: NativeBookLayout, font: String, heading: String
) {
    private val file = AtomicFile(File(directory, "recent-reader-pages.gz"))
    private val book = engine.book
    private val identity by lazy {
        val m = engine.metrics
        listOf(1, Build.FINGERPRINT, Locale.getDefault(), book.language, book.text.length,
            book.text.hashCode(), book.blocks.hashCode(), book.contents.hashCode(), book.anchors.hashCode(),
            font, heading, m.width, m.height, m.size, m.spacing, m.indent, m.gap, m.justify,
            m.hyphenate, m.chapterBreak, m.weight, m.letters, m.spread).joinToString("|")
    }

    fun read(): PageTable? = synchronized(lock) {
        if (!file.baseFile.exists()) return null
        try {
            file.openRead().use { raw ->
                DataInputStream(GZIPInputStream(raw).buffered()).use { input ->
                    if (input.readUTF() != identity) return null
                    val count = input.readInt()
                    require(count in 1..MAX_PAGES)
                    var remaining = MAX_SLICES
                    var previous = -1
                    val pages = List(count) {
                        val offset = input.readInt()
                        require(offset in book.text.indices && offset > previous)
                        previous = offset
                        val size = input.readInt()
                        require(size in 0..remaining)
                        remaining -= size
                        if (size == 0) {
                            val block = book.blocks[input.readInt()]
                            require(block.start == offset)
                            BookPage(offset, emptyList(), requireNotNull(block.image))
                        } else {
                            val slices = List(size) {
                                val block = input.readInt()
                                val top = input.readInt()
                                val bottom = input.readInt()
                                val y = input.readInt()
                                require(book.blocks[block].image == null && top >= 0 && bottom > top &&
                                    y in 0 until engine.metrics.height)
                                PageSlice(block, top, bottom, y)
                            }
                            BookPage(offset, slices)
                        }
                    }
                    require(input.read() == -1) // also verifies the gzip checksum
                    PageTable(engine, pages)
                }
            }
        } catch (_: Exception) {
            null // A truncated or obsolete index is rebuilt from the publication.
        }
    }

    fun write(table: PageTable) = synchronized(lock) {
        if (!table.complete || table.pages.size > MAX_PAGES ||
            table.pages.sumOf { it.slices.size } > MAX_SLICES) return@synchronized
        val raw = try { file.startWrite() } catch (_: Exception) { return@synchronized }
        try {
            val gzip = GZIPOutputStream(raw)
            val output = DataOutputStream(gzip.buffered())
            output.writeUTF(identity)
            output.writeInt(table.pages.size)
            for (page in table.pages) {
                output.writeInt(page.start)
                output.writeInt(page.slices.size)
                if (page.image != null) output.writeInt(book.blocks.binarySearchBy(page.start) { it.start })
                for (slice in page.slices) {
                    output.writeInt(slice.block)
                    output.writeInt(slice.top)
                    output.writeInt(slice.bottom)
                    output.writeInt(slice.y)
                }
            }
            output.flush()
            gzip.finish()
            file.finishWrite(raw)
            gzip.close()
        } catch (_: Exception) {
            file.failWrite(raw)
        }
    }

    private companion object {
        val lock = Any()
        const val MAX_PAGES = 60_000
        const val MAX_SLICES = 250_000
    }
}
