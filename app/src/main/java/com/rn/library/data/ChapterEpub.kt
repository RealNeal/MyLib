package com.rn.library.data

import java.io.Closeable
import java.io.File
import java.util.UUID
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Reuse the reader's normalized blocks. Only one source publication is open at a time. */
internal class ChapterEpub(private val target: File, private val title: String, private val checkActive: () -> Unit) : Closeable {
    private val zip = ZipOutputStream(target.outputStream().buffered())
    private val manifest = StringBuilder()
    private val spine = StringBuilder()
    private val navigation = StringBuilder()
    private var total = 0
    private var volume = 0
    private var language = "und"
    private val html = """<html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops"><head><title>${title.xmlEscaped()}</title></head><body>"""

    private fun entry(path: String, data: ByteArray, stored: Boolean = false) {
        checkActive()
        check(target.parentFile!!.usableSpace > data.size + 16L * 1024 * 1024) { "Недостаточно места" }
        zip.putNextEntry(ZipEntry(path).apply {
            if (stored) {
                method = ZipEntry.STORED
                size = data.size.toLong()
                crc = CRC32().apply { update(data) }.value
            }
        })
        zip.write(data)
        zip.closeEntry()
    }

    private fun start() {
        entry("mimetype", "application/epub+zip".toByteArray(), true)
        entry("META-INF/container.xml", """<container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container"><rootfiles><rootfile full-path="book.opf" media-type="application/oebps-package+xml"/></rootfiles></container>""".toByteArray())
    }

    fun add(file: File, name: String) {
        if (volume++ == 0) start()
        val book = loadReaderBook(file, null)
        total += book.text.length
        require(!book.fixedPages && total <= 23_900_000) { "Слишком много текста для одной книги" }
        if (volume == 1) language = book.language
        val prefix = "v$volume"
        val images = book.blocks.mapNotNull { it.image?.resource }.distinct()
        val paths = images.mapIndexed { i, key ->
            val bytes = checkNotNull(readReaderResource(file, book, key)) { "Не удалось открыть иллюстрацию: $name" }
            val mime = android.graphics.BitmapFactory.Options().run {
                inJustDecodeBounds = true
                android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, this)
                outMimeType ?: "image/svg+xml"
            }
            val id = "${prefix}img$i"
            val path = "$id.${mime.substringAfter('/').substringBefore('+')}"
            entry(path, bytes, true)
            manifest.append("""<item id="$id" href="$path" media-type="$mime"/>""")
            key to path
        }.toMap()

        // Split long documents so opening a collection never builds one giant DOM.
        val parts = mutableListOf<Int>()
        var first = -1
        val files = book.blocks.mapIndexed { i, block ->
            if (first < 0 || block.start - first >= 250_000 || i - parts.last() >= 5000) {
                parts += i
                first = block.start
            }
            "${prefix}p${parts.size}"
        }
        fun reference(offset: Int): String {
            val found = book.blocks.binarySearchBy(offset) { it.start }
            val index = if (found >= 0) found else (-found - 2).coerceIn(book.blocks.indices)
            return "${files[index]}.xhtml#b$index"
        }
        navigation.append("""<li><a href="${reference(0)}">${name.xmlEscaped()}</a></li>""")
        for (link in book.contents) {
            val offset = book.anchors[link.target] ?: continue
            if (offset > 0) navigation.append("""<li><a href="${reference(offset)}">${link.title.xmlEscaped()}</a></li>""")
        }

        val notes = book.footnotes.keys.withIndex().associate { it.value to "n${it.index}" }
        if (notes.isNotEmpty()) {
            val path = "${prefix}notes.xhtml"
            val body = buildString {
                append(html)
                for ((key, text) in book.footnotes)
                    append("""<aside id="${notes[key]}" epub:type="footnote">${text.xmlEscaped()}</aside>""")
                append("</body></html>")
            }
            entry(path, body.toByteArray())
            manifest.append("""<item id="${prefix}notes" href="$path" media-type="application/xhtml+xml"/>""")
        }
        for ((part, start) in parts.withIndex()) {
            val id = files[start]
            val body = buildString {
                append(html)
                for (i in start until parts.getOrElse(part + 1) { book.blocks.size }) {
                    checkActive()
                    val block = book.blocks[i]
                    val picture = block.image
                    if (picture != null) {
                        append("""<img id="b$i" alt="" src="${paths.getValue(picture.resource)}"/>""")
                        continue
                    }
                    val tag = if (block.heading) "h2" else "p"
                    append("""<$tag id="b$i">""")
                    var at = block.start
                    for (run in block.runs) {
                        append(book.text.substring(at, run.start).xmlEscaped())
                        val href = run.link?.let { key ->
                            notes[key]?.let { "${prefix}notes.xhtml#$it" } ?: book.anchors[key]?.let(::reference)
                        }
                        if (href != null) append("""<a href="$href">""")
                        if (run.style and 1 != 0) append("<b>")
                        if (run.style and 2 != 0) append("<i>")
                        append(book.text.substring(run.start, run.end).xmlEscaped())
                        if (run.style and 2 != 0) append("</i>")
                        if (run.style and 1 != 0) append("</b>")
                        if (href != null) append("</a>")
                        at = run.end
                    }
                    append(book.text.substring(at, block.end).xmlEscaped()).append("</$tag>")
                }
                append("</body></html>")
            }
            entry("$id.xhtml", body.toByteArray())
            manifest.append("""<item id="$id" href="$id.xhtml" media-type="application/xhtml+xml"/>""")
            spine.append("""<itemref idref="$id"/>""")
        }
    }

    fun finish() {
        require(volume > 0)
        entry("nav.xhtml", """$html<nav epub:type="toc" role="doc-toc"><ol>$navigation</ol></nav></body></html>""".toByteArray())
        entry("book.opf", """<package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="uid">
            <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
            <dc:identifier id="uid">urn:uuid:${UUID.randomUUID()}</dc:identifier>
            <dc:title>${title.xmlEscaped()}</dc:title><dc:language>${language.xmlEscaped()}</dc:language>
            </metadata><manifest><item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/>
            $manifest</manifest><spine>$spine</spine></package>""".toByteArray())
    }

    override fun close() = zip.close()
}
