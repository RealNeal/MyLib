package com.rn.library.data

import android.net.Uri
import android.text.Html
import java.io.File
import java.util.zip.ZipFile

import org.w3c.dom.Element
import javax.xml.parsers.DocumentBuilderFactory
import android.util.Xml
import org.xmlpull.v1.XmlPullParser

data class PublicationInfo(
    val title: String = "", val author: String = "", val description: String = "",
    val year: String = "", val genres: List<String> = emptyList(), val tags: List<String> = emptyList(),
    val links: List<String> = emptyList(), val alternative: String = "", val cover: String? = null
)
data class ChapterLink(val title: String, val item: Int)
data class LocalPublication(
    val blocks: List<String> = emptyList(), val pages: List<String> = emptyList(),
    val contents: List<ChapterLink> = emptyList(), val embeddedCover: String? = null
)

private fun ZipFile.bytes(path: String, limit: Int): ByteArray? {
    val e = getEntry(path) ?: return null
    require(e.size in 0..limit.toLong())
    return getInputStream(e).use { input ->
        ByteArray(e.size.toInt()).also { java.io.DataInputStream(input).readFully(it) }
    }
}

private fun ZipFile.xml(path: String): Element? = bytes(path, 4_000_000)?.let(::publicationXml)
private fun publicationXml(data: ByteArray): Element {
    val tree = DocumentBuilderFactory.newInstance().newDocumentBuilder().newDocument()
    val parser = Xml.newPullParser()
    parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
    parser.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false)
    parser.setInput(data.inputStream(), null)
    var current: org.w3c.dom.Node = tree
    var nodes = 0
    while (parser.eventType != XmlPullParser.END_DOCUMENT) {
        when (parser.eventType) {
            XmlPullParser.START_TAG -> {
                require(parser.depth < 128 && ++nodes <= 100_000)
                val element = tree.createElementNS(parser.namespace.takeIf { it.isNotEmpty() }, parser.name)
                repeat(parser.attributeCount) { i ->
                    val prefix = parser.getAttributePrefix(i)
                    val key = if (prefix.isNullOrEmpty()) parser.getAttributeName(i) else prefix + ":" + parser.getAttributeName(i)
                    element.setAttribute(key, parser.getAttributeValue(i))
                }
                current.appendChild(element)
                current = element
            }
            XmlPullParser.TEXT, XmlPullParser.CDSECT, XmlPullParser.ENTITY_REF -> if (current is Element) {
                val value = parser.text ?: plain("&" + parser.name + ";")
                current.appendChild(tree.createTextNode(value))
            }
            XmlPullParser.END_TAG -> current = current.parentNode
        }
        parser.nextToken()
    }
    return tree.documentElement
}
private fun Element.elements(name: String): List<Element> {
    val nodes = getElementsByTagNameNS("*", name)
    return List(nodes.length) { nodes.item(it) as Element }
}
private fun Element.field(name: String) = elements(name).firstOrNull()?.textContent?.trim().orEmpty()
private fun resolve(base: String, href: String): String {
    val parts = mutableListOf<String>()
    val parent = base.substringBeforeLast('/', "")
    for (p in (parent + "/" + Uri.decode(href)).split('/')) when (p) {
        "", "." -> Unit
        ".." -> if (parts.isNotEmpty()) parts.removeAt(parts.lastIndex)
        else -> parts.add(p)
    }
    return parts.joinToString("/")
}
private class PackageIndex(zip: ZipFile) {
    val path = requireNotNull(zip.xml("META-INF/container.xml")?.elements("rootfile")?.firstOrNull()).getAttribute("full-path")
    val opf = requireNotNull(zip.xml(path))
    val manifest = opf.elements("item").associateBy { it.getAttribute("id") }
    val spine = opf.elements("itemref").mapNotNull { manifest[it.getAttribute("idref")] }
    fun pathOf(item: Element) = resolve(path, item.getAttribute("href"))
    val cover = (manifest.values.find { "cover-image" in it.getAttribute("properties").split(' ') }
        ?: manifest[opf.elements("meta").find { it.getAttribute("name") == "cover" }?.getAttribute("content")])?.let(::pathOf)
}
private val imageExt = setOf("png","jpg","jpeg","webp","gif")
private val digits = Regex("\\d+")
private fun ZipFile.images() = entries().asSequence().filter {
    !it.isDirectory && !it.name.startsWith("__MACOSX/") && it.name.substringAfterLast('.').lowercase() in imageExt
}.map { it.name }.sortedWith(naturalOrder).toList()
private fun ZipFile.comicInfo() = entries().asSequence().find { it.name.substringAfterLast('/').equals("ComicInfo.xml",true) }?.let { xml(it.name) }
private fun String.terms() = split(',', ';').map(String::trim).filter(String::isNotEmpty)
private fun plain(html: String) = Html.fromHtml(html, Html.FROM_HTML_MODE_LEGACY).toString().trim()

private val txtFields = mapOf("title" to "title", "название" to "title", "author" to "author",
    "автор" to "author", "year" to "year", "год" to "year", "description" to "description",
    "описание" to "description", "genre" to "genre", "жанры" to "genre", "жанр" to "genre",
    "tags" to "tags", "теги" to "tags")

fun publicationInfo(file: File): PublicationInfo {
    when (file.extension.lowercase()) {
        "fb2", "zip" -> return fictionBook(file, true).first
        "html", "htm", "md", "markdown" -> return markup(file).first
        "pdf" -> return PublicationInfo()
    }
    if (file.extension.equals("txt", true)) return file.bufferedReader().use { reader ->
        val header = linkedMapOf<String,String>()
        for (i in 0 until 30) {
            val line = reader.readLine()?.removePrefix("\uFEFF") ?: break
            if (line.trim() == "---" || (i == 0 && line.isBlank())) continue
            val key = line.substringBefore(':').trim().lowercase()
            if (':' !in line || key !in txtFields) break
            header[txtFields.getValue(key)] = line.substringAfter(':').trim()
        }
        PublicationInfo(title = header["title"].orEmpty(), author = header["author"].orEmpty(),
            year = header["year"].orEmpty(), description = header["description"].orEmpty(),
            genres = header["genre"].orEmpty().terms(), tags = header["tags"].orEmpty().terms())
    }
    return ZipFile(file).use { zip ->
        val info = if (file.extension.equals("epub",true)) {
            val pkg = PackageIndex(zip)
            val meta = pkg.opf.elements("metadata").firstOrNull() ?: return@use PublicationInfo()
            val titles = meta.elements("title").map { it.textContent.trim() }
            PublicationInfo(title = titles.firstOrNull().orEmpty(), alternative = titles.drop(1).joinToString("; "),
                author = meta.elements("creator").joinToString(", ") { it.textContent.trim() },
                description = plain(meta.field("description")), year = Regex("\\b\\d{4}\\b").find(meta.field("date"))?.value.orEmpty(),
                genres = meta.elements("subject").map { it.textContent.trim() }.filter(String::isNotBlank),
                links = meta.elements("source").map { it.textContent.trim() }.filter { it.startsWith("https://") || it.startsWith("http://") },
                cover = pkg.cover)
        } else {
            val meta = zip.comicInfo()
            PublicationInfo(title = meta?.field("Title").orEmpty(), author = meta?.field("Writer").orEmpty(),
                description = meta?.field("Summary").orEmpty(), year = meta?.field("Year").orEmpty(),
                genres = meta?.field("Genre").orEmpty().terms(), tags = meta?.field("Tags").orEmpty().terms(),
                links = meta?.field("Web").orEmpty().split(Regex("\\s+")).filter { it.startsWith("https://") || it.startsWith("http://") },
                cover = zip.images().firstOrNull())
        }
        val coverPath = info.cover?.let { path ->
            zip.bytes(path, 16_000_000)?.let { bytes ->
                File(file.parentFile, file.nameWithoutExtension + ".cover." + path.substringAfterLast('.', "jpg").filter(Char::isLetterOrDigit).take(5))
                    .also { it.writeBytes(bytes) }.absolutePath
            }
        }
        info.copy(cover = coverPath)
    }
}

private val heading = Regex("""(?i)^(?:(?:глава|часть|книга|chapter|part|book|chapitre|kapitel|cap[ií]tulo)\s+\S+.*|(?:пролог|эпилог|prologue|epilogue)|第.{1,12}[章节章回話部].*|제\s*\d+\s*장.*)$""")
private fun blocks(text: String) = text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.flatMap { it.chunked(3000).asSequence() }.toList()
fun readPublication(file: File): LocalPublication {
    when (file.extension.lowercase()) {
        "fb2", "zip" -> return fictionBook(file, false).second
        "html", "htm", "md", "markdown" -> return markup(file).second
        "pdf" -> return withPdf(file) { pdf ->
            val pages = List(pdf.pageCount) { it.toString() }
            LocalPublication(pages = pages, embeddedCover = pages.firstOrNull())
        }
    }
    if (file.extension.equals("txt",true)) {
        require(file.length() <= 24_000_000)
        val lines = blocks(file.readText().removePrefix("\uFEFF"))
        return LocalPublication(blocks = lines, contents = lines.mapIndexedNotNull { i, line ->
            if (line.length <= 160 && heading.matches(line)) ChapterLink(line,i) else null
        })
    }
    return ZipFile(file).use { zip ->
        if (file.extension.equals("cbz", true)) {
            val pages = zip.images()
            val toc = zip.comicInfo()?.elements("Page").orEmpty().mapNotNull {
                val i = it.getAttribute("Image").toIntOrNull() ?: return@mapNotNull null
                it.getAttribute("Bookmark").takeIf { label -> label.isNotBlank() && i in pages.indices }?.let { label -> ChapterLink(label,i) }
            }
            return@use LocalPublication(pages = pages, contents = toc.ifEmpty {
                pages.mapIndexedNotNull { i, path ->
                    val folder = path.substringBeforeLast('/', "")
                    if (folder.isNotEmpty() && (i == 0 || pages[i - 1].substringBeforeLast('/', "") != folder))
                        ChapterLink(folder.substringAfterLast('/'), i) else null
                }
            }, embeddedCover = pages.firstOrNull())
        }
        val pkg = PackageIndex(zip)
        val body = mutableListOf<String>()
        val targets = mutableMapOf<String,Int>()
        var total = 0
        for (item in pkg.spine) {
            val path = pkg.pathOf(item)
            if ("nav" in item.getAttribute("properties").split(' ')) continue
            val root = zip.xml(path) ?: continue
            targets[path] = body.size
            val paragraph = StringBuilder()
            fun flush() {
                body += blocks(paragraph.toString().replace(Regex("\\s+"), " "))
                paragraph.clear()
            }
            fun visit(node: org.w3c.dom.Node) {
                if (node !is Element) {
                    if (node.nodeType == org.w3c.dom.Node.TEXT_NODE || node.nodeType == org.w3c.dom.Node.CDATA_SECTION_NODE) paragraph.append(node.nodeValue)
                    return
                }
                val name = node.localName ?: node.tagName
                if (name in setOf("head","style","script")) return
                val separate = name in setOf("p","div","section","li","br","h1","h2","h3","h4","blockquote")
                val id = node.getAttribute("id")
                if (separate || id.isNotBlank()) flush()
                if (id.isNotBlank()) targets[path + "#" + id] = body.size
                var child = node.firstChild
                while (child != null) { visit(child); child = child.nextSibling }
                if (separate) flush()
            }
            val content = root.elements("body").firstOrNull() ?: root
            total += content.textContent.length
            require(total < 24_000_000)
            visit(content)
            flush()
        }
        val nav = pkg.manifest.values.find { "nav" in it.getAttribute("properties").split(' ') }
        val ncx = pkg.manifest.values.find { it.getAttribute("media-type") == "application/x-dtbncx+xml" }
        fun link(path: String, href: String, title: String): ChapterLink? {
            val key = if (href.startsWith("#")) path + href else resolve(path,href)
            val pos = targets[key] ?: targets[key.substringBefore('#')] ?: return null
            return ChapterLink(title.trim(),pos).takeIf { title.isNotBlank() && pos in body.indices }
        }
        val toc = nav?.let(pkg::pathOf)?.let { path ->
            zip.xml(path)?.elements("nav")?.find { "toc" in it.getAttribute("epub:type").split(' ') || it.getAttribute("role") == "doc-toc" }
                ?.elements("a")?.mapNotNull { link(path,it.getAttribute("href"),it.textContent) }
        }.orEmpty().ifEmpty {
            ncx?.let(pkg::pathOf)?.let { path -> zip.xml(path)?.elements("navPoint")?.mapNotNull {
                link(path,it.elements("content").firstOrNull()?.getAttribute("src").orEmpty(),it.field("navLabel"))
            } }.orEmpty()
        }
        LocalPublication(blocks = body, contents = toc, embeddedCover = pkg.cover)
    }
}
fun publicationImage(file: File, entry: String): ByteArray? =
    if (file.extension.equals("pdf", true)) pdfPage(file, entry.toInt())
    else ZipFile(file).use { it.bytes(entry, 24_000_000) }

internal fun <T> withPdf(file: File, action: (android.graphics.pdf.PdfRenderer) -> T): T =
    android.os.ParcelFileDescriptor.open(file, android.os.ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
        android.graphics.pdf.PdfRenderer(descriptor).use(action)
    }

private fun pdfPage(file: File, index: Int): ByteArray = withPdf(file) { pdf -> renderPdfPage(pdf, index) }

internal fun renderPdfPage(pdf: android.graphics.pdf.PdfRenderer, index: Int): ByteArray =
    pdf.openPage(index).use { page ->
        val scale = 2000f / maxOf(page.width, page.height, 1)
        val bitmap = android.graphics.Bitmap.createBitmap((page.width*scale).toInt().coerceAtLeast(1),
            (page.height*scale).toInt().coerceAtLeast(1), android.graphics.Bitmap.Config.ARGB_8888)
        try {
            bitmap.eraseColor(android.graphics.Color.WHITE)
            page.render(bitmap,null,null,android.graphics.pdf.PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
            java.io.ByteArrayOutputStream().use { out ->
                bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG,100,out)
                out.toByteArray()
            }
        } finally { bitmap.recycle() }
    }

private fun fictionBook(file: File, metadataOnly: Boolean): Pair<PublicationInfo,LocalPublication> {
    val limit = 24_000_000
    val data = if (file.extension.equals("zip",true)) ZipFile(file).use { zip ->
        val path = zip.entries().asSequence().first { !it.isDirectory && it.name.endsWith(".fb2",true) }.name
        requireNotNull(zip.bytes(path,limit))
    } else {
        require(file.length() <= limit)
        file.readBytes()
    }
    val root = publicationXml(data)
    require(root.localName == "FictionBook")
    val info = root.elements("title-info").firstOrNull()
    val coverId = info?.elements("coverpage")?.firstOrNull()?.elements("image")?.firstOrNull()?.let { img ->
        (0 until img.attributes.length).map { img.attributes.item(it) }.find { it.nodeName.substringAfter(':') == "href" }?.nodeValue?.removePrefix("#")
    }
    val cover = coverId?.let { File(file.parentFile,file.name + ".cover") }
    if (cover != null && !cover.isFile) {
        val binary = root.elements("binary").find { it.getAttribute("id") == coverId }
        if (binary != null) runCatching { cover.writeBytes(android.util.Base64.decode(binary.textContent,android.util.Base64.DEFAULT)) }
    }
    if (metadataOnly) {
        val authors = info?.elements("author").orEmpty().map { a ->
            listOf(a.field("first-name"),a.field("middle-name"),a.field("last-name")).filter(String::isNotBlank).joinToString(" ").ifBlank { a.field("nickname") }
        }
        val date = info?.elements("date")?.firstOrNull()
        val year = Regex("\\b\\d{4}\\b").find(date?.getAttribute("value").orEmpty() + " " + date?.textContent.orEmpty())?.value.orEmpty()
        return PublicationInfo(title=info?.field("book-title").orEmpty(), author=authors.joinToString(", "),
            description=info?.elements("annotation")?.firstOrNull()?.elements("p").orEmpty().joinToString("\n") { it.textContent },
            year=year, genres=info?.elements("genre").orEmpty().map { it.textContent.trim() }, tags=info?.field("keywords").orEmpty().terms(),
            cover=cover?.takeIf(File::isFile)?.absolutePath) to LocalPublication()
    }
    val text = mutableListOf<String>()
    val toc = mutableListOf<ChapterLink>()
    fun visit(e: Element) {
        when(e.localName) {
            "title" -> {
                val title = e.elements("p").joinToString(" ") { it.textContent.trim() }.ifBlank { e.textContent.trim() }
                if (title.isNotBlank()) { toc += ChapterLink(title,text.size); text += blocks(title) }
            }
            "p","v","subtitle","text-author","td","th" -> text += blocks(e.textContent)
            else -> for (i in 0 until e.childNodes.length) (e.childNodes.item(i) as? Element)?.let(::visit)
        }
    }
    root.elements("body").forEach(::visit)
    return PublicationInfo() to LocalPublication(blocks=text, contents=toc, embeddedCover=cover?.takeIf(File::isFile)?.absolutePath)
}

private fun markup(file: File): Pair<PublicationInfo,LocalPublication> {
    require(file.length() <= 16_000_000)
    val raw = file.readText().removePrefix("\uFEFF")
    val html = file.extension.startsWith("ht",true)
    val text = mutableListOf<String>()
    val toc = mutableListOf<ChapterLink>()
    fun append(value: String, heading: Boolean) {
        val parts = blocks(value)
        if (heading && parts.isNotEmpty()) toc += ChapterLink(parts.first(),text.size)
        text += parts
    }
    if (html) {
        val body = raw.replace(Regex("(?is)<(script|style|head)\\b[^>]*>.*?</\\1\\s*>"),"")
        var cursor = 0
        for (h in Regex("(?is)<h([1-6])\\b[^>]*>(.*?)</h\\1\\s*>").findAll(body)) {
            append(plain(body.substring(cursor,h.range.first)),false)
            append(plain(h.groupValues[2]),true)
            cursor = h.range.last+1
        }
        append(plain(body.substring(cursor)),false)
    } else {
        val heading = Regex("^#{1,6}\\s+(.+)$")
        for (line in raw.lineSequence()) {
            val h = heading.matchEntire(line.trim())
            append(h?.groupValues?.get(1) ?: line,h != null)
        }
    }
    val title = if (html) Regex("(?is)<title\\b[^>]*>(.*?)</title>").find(raw)?.groupValues?.get(1)?.let(::plain) else null
    return PublicationInfo(title=title ?: toc.firstOrNull()?.title.orEmpty()) to LocalPublication(blocks=text,contents=toc)
}
