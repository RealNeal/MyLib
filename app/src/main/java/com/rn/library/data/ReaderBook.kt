package com.rn.library.data

import android.net.Uri
import android.util.Base64
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.parser.Parser
import org.commonmark.parser.Parser as MarkdownParser
import org.commonmark.renderer.html.HtmlRenderer
import java.io.File
import java.util.zip.ZipFile
import java.security.MessageDigest

data class ReaderEntry(val title: String, val target: String, val depth: Int = 0)
data class ReaderIllustration(val id: String, val resource: String)
data class ReaderRun(val start: Int, val end: Int, val style: Int, val link: String?)
data class ReaderBlock(
    val start: Int, val end: Int, val heading: Boolean = false,
    val image: ReaderIllustration? = null, val runs: List<ReaderRun> = emptyList()
)
class ReaderBook(
    val text: String,
    val blocks: List<ReaderBlock>,
    val anchors: Map<String, Int>,
    val contents: List<ReaderEntry>,
    val illustrations: List<ReaderIllustration>,
    val resources: Map<String, String>,
    val binaries: Map<String, ByteArray>,
    val footnotes: Map<String, String>,
    val fixedPages: Boolean,
    val language: String = "und"
)

private fun anchor(value: String): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray())
    val hex = "0123456789abcdef"
    return buildString(25) {
        append('a')
        for (i in 0 until 12) {
            val byte = digest[i].toInt() and 255
            append(hex[byte ushr 4]).append(hex[byte and 15])
        }
    }
}

private fun resolveBookPath(base: String, href: String): String {
    if (href.startsWith("#")) return base + Uri.decode(href)
    val result = mutableListOf<String>()
    for (part in (base.substringBeforeLast('/', "") + "/" + Uri.decode(href)).split('/')) {
        when (part) {
            "", "." -> Unit
            ".." -> if (result.isNotEmpty()) result.removeAt(result.lastIndex)
            else -> result += part
        }
    }
    return result.joinToString("/")
}

private fun ZipFile.readEntry(path: String, limit: Int = 24_000_000): ByteArray? {
    val entry = getEntry(path) ?: return null
    require(entry.size in 0..limit.toLong())
    return getInputStream(entry).use { input ->
        ByteArray(entry.size.toInt()).also { java.io.DataInputStream(input).readFully(it) }
    }
}

fun readReaderResource(file: File, book: ReaderBook, key: String): ByteArray? {
    book.binaries[key]?.let { return it }
    val path = book.resources[key] ?: return null
    if (file.extension.equals("pdf", true)) return publicationImage(file, path)
    return ZipFile(file).use { it.readEntry(path) }
}

fun loadReaderBook(file: File, cover: ByteArray?): ReaderBook {
    var language = java.util.Locale.getDefault().language
    fun xml(data: ByteArray): org.jsoup.nodes.Document = Jsoup.parse(data.inputStream(),null,"",Parser.xmlParser()).also { doc ->
        doc.getAllElements().forEach { element ->
            if (':' in element.tagName()) element.tagName(element.tagName().substringAfter(':'))
        }
    }
    val resources = linkedMapOf<String, String>()
    val binaries = linkedMapOf<String, ByteArray>()
    val images = mutableListOf<ReaderIllustration>()
    val contents = mutableListOf<ReaderEntry>()
    val notes = linkedMapOf<String, String>()
    val text = StringBuilder()
    val blocks = mutableListOf<ReaderBlock>()
    val anchors = linkedMapOf<String, Int>()
    fun finish(start: Int, heading: Boolean = false, picture: ReaderIllustration? = null,
               runs: List<ReaderRun> = emptyList()) {
        if (text.length <= start) return
        require(text.length <= 24_000_000) { "Book text too large" }
        // Bound each StaticLayout even when an export contains a single huge paragraph.
        var from = start
        while (from < text.length) {
            var end = minOf(text.length, from + 8192)
            if (end < text.length) {
                val space = (end-1 downTo end-256).firstOrNull { text[it] == ' ' } ?: -1
                if (space >= end-256) end = space+1
                if (text[end-1].isHighSurrogate()) end--
            }
            val spans = if (from == start && end == text.length) runs else runs.mapNotNull { run ->
                if (run.start >= end || run.end <= from) null
                else run.copy(start=maxOf(from,run.start),end=minOf(end,run.end))
            }
            blocks += ReaderBlock(from,end,heading,picture,spans)
            from = end
        }
        text.append('\n')
    }
    fun addImage(key: String, id: String = "illustration-" + images.size) {
        val item = ReaderIllustration(id, key)
        if (id != "cover") images += item
        anchors[id] = text.length
        text.append('\uFFFC')
        finish(text.length - 1, picture = item)
    }
    fun resource(path: String): String {
        val key = anchor("resource:" + path)
        resources[key] = path
        return key
    }
    // Consume a single chapter while its parse tree is alive. Offsets refer to
    // normalized book text and do not depend on font, screen size or pagination.
    val spaces = Regex("[\\s\\u00a0]+")
    val separate = setOf("p","section","div","article","header","li","br","blockquote","pre","tr","figure","figcaption")
    val headings = setOf("h1","h2","h3","h4","h5","h6")
    fun appendChapter(root: Element, path: String, fb2: Boolean = false) {
        var start = text.length
        var heading = false
        var runs = mutableListOf<ReaderRun>()
        fun flush() {
            if (text.length == start) return
            finish(start, heading, runs = runs)
            runs = mutableListOf()
            start = text.length
        }
        fun visit(node: org.jsoup.nodes.Node, style: Int, link: String?, depth: Int) {
            require(depth < 256)
            if (node is org.jsoup.nodes.TextNode) {
                val value = node.wholeText.replace(spaces, " ")
                val from = text.length
                val skip = if ((from == start || text.last() == ' ') && value.startsWith(' ')) 1 else 0
                text.append(value, skip, value.length)
                if (text.length > from && (style != 0 || link != null)) runs += ReaderRun(from, text.length, style, link)
                return
            }
            if (node !is Element) return
            val tag = node.normalName()
            if (tag in setOf("script","style","head","noscript","iframe","audio","video") || node.hasAttr("hidden")) return
            if (node.attr("epub:type") in setOf("footnote","endnote") || node.attr("role") in setOf("doc-footnote","doc-endnote")) {
                if (node.id().isNotBlank()) notes[anchor(path+"#"+node.id())] = node.text()
                return
            }
            val isHeading = tag in headings
            val boundary = tag in separate || isHeading || tag == "img" || tag == "image"
            if (boundary) flush()
            if (node.id().isNotBlank()) anchors[anchor(path+"#"+node.id())] = text.length
            if (tag == "img" || tag == "image") {
                val src = node.attr("src").ifBlank { node.attr("xlink:href") }.ifBlank { node.attr("href") }
                if (src.isNotBlank() && !src.contains("://") && !src.startsWith("data:",true)) {
                    val key = resource(if (fb2) "binary:"+src.removePrefix("#") else resolveBookPath(path,src))
                    if (fb2 && key in binaries || !fb2 && file.extension.equals("epub",true)) addImage(key)
                }
                start = text.length
                return
            }
            val oldHeading = heading
            if (isHeading) heading = true
            val format = when(tag) {
                "b","strong" -> style or 1
                "em","i" -> style or 2
                else -> style
            }
            val target = if (tag == "a") node.attr("href").takeIf { it.isNotBlank() && !it.contains("://") }
                ?.let { anchor(resolveBookPath(path,it)) } else link
            if (tag == "li") text.append("• ")
            if (tag == "td" && text.length > start) text.append("  ")
            for (child in node.childNodes()) visit(child,format,target,depth+1)
            if (boundary) flush()
            heading = oldHeading
        }
        visit(root,0,null,0)
        flush()
    }
    var coverResource: String? = cover?.let {
        binaries["cover"] = it
        "cover"
    }
    var fixed = false
    when (file.extension.lowercase()) {
        "epub" -> ZipFile(file).use { zip ->
            val container = xml(requireNotNull(zip.readEntry("META-INF/container.xml")))
            val opfPath = container.selectFirst("rootfile")!!.attr("full-path")
            val opf = xml(requireNotNull(zip.readEntry(opfPath)))
            language = opf.getElementsByTag("language").firstOrNull()?.text()?.takeIf { it.isNotBlank() } ?: language
            val manifest = opf.select("manifest > item").associateBy { it.id() }
            val coverItem = manifest.values.find { "cover-image" in it.attr("properties").split(' ') }
                ?: manifest[opf.selectFirst("meta[name=cover]")?.attr("content")]
            val embeddedCover = coverItem?.let { resolveBookPath(opfPath,it.attr("href")) }
            if (coverResource == null && embeddedCover != null) coverResource = resource(embeddedCover)
            // Keep at most one chapter's parse tree alive at a time.
            fun chapter(path: String): Element? {
                val bytes = zip.readEntry(path) ?: return null
                return xml(bytes).getElementsByTag("body").firstOrNull()
                    ?: Jsoup.parse(bytes.inputStream(),null,"").body()
            }
            coverResource?.let { addImage(it,"cover") }
            val nav = manifest.values.find { "nav" in it.attr("properties").split(' ') }
            nav?.let { item ->
                val path = resolveBookPath(opfPath,item.attr("href"))
                val navigation = chapter(path)?.select("nav")?.find { "toc" in it.attr("epub:type").split(' ') || it.attr("role")=="doc-toc" }
                navigation?.select("a[href]")?.forEach { contents += ReaderEntry(it.text(),anchor(resolveBookPath(path,it.attr("href"))), (it.parents().count { p -> p.normalName() == "li" } - 1).coerceAtLeast(0)) }
            }
            if (contents.isEmpty()) manifest.values.find { it.attr("media-type")=="application/x-dtbncx+xml" }?.let {
                val path = resolveBookPath(opfPath,it.attr("href"))
                zip.readEntry(path)?.let { data ->
                    val ncx = xml(data)
                    ncx.select("navPoint").forEach { point ->
                        val ref = point.selectFirst("content")?.attr("src")
                        if (ref != null) contents += ReaderEntry(point.selectFirst("navLabel")?.text().orEmpty(),anchor(resolveBookPath(path,ref)), point.parents().count { p -> p.normalName() == "navpoint" })
                    }
                }
            }
            val buildContents = contents.isEmpty()
            val visited = mutableSetOf<String>()
            for (ref in opf.select("spine > itemref")) {
                val item = manifest[ref.attr("idref")] ?: continue
                if ("nav" in item.attr("properties").split(' ')) continue
                if (item.attr("media-type") !in setOf("application/xhtml+xml","text/html")) continue
                val path = resolveBookPath(opfPath,item.attr("href"))
                visited.add(path)
                val body = chapter(path) ?: continue
                if (!body.hasText() && body.select("img,image").size == 1) {
                    val img = body.selectFirst("img,image")!!
                    val src = img.attr("src").ifBlank { img.attr("xlink:href") }
                    if (resolveBookPath(path,src) == embeddedCover) continue
                }
                if(buildContents) body.select("h1,h2,h3").forEachIndexed { index, heading ->
                    if(heading.id().isBlank()) heading.attr("id","heading-$index")
                    contents += ReaderEntry(heading.text(),anchor(path+"#"+heading.id()), heading.tagName().last() - '1')
                }
                anchors[anchor(path)] = text.length
                appendChapter(body,path)
            }
            require(blocks.any { it.image?.id != "cover" }) { "EPUB spine contains no readable chapters" }
            // Notes can also live outside the reading order.
            for (item in manifest.values) {
                if (item.attr("media-type") !in setOf("application/xhtml+xml","text/html")) continue
                val path = resolveBookPath(opfPath,item.attr("href"))
                if (path in visited) continue
                val body = chapter(path) ?: continue
                for (e in body.select("[id]")) {
                    if (e.attr("epub:type") in setOf("footnote","endnote") || e.attr("role") in setOf("doc-footnote","doc-endnote"))
                        notes[anchor(path+"#"+e.id())]=e.text()
                }
            }
        }
        "fb2","zip" -> {
            val data = if (file.extension.equals("zip",true)) ZipFile(file).use { zip ->
                val entry = zip.entries().asSequence().first { it.name.endsWith(".fb2",true) }
                requireNotNull(zip.readEntry(entry.name))
            } else { require(file.length() < 24_000_000); file.readBytes() }
            val xml = xml(data)
            language = xml.selectFirst("title-info > lang")?.text()?.takeIf { it.isNotBlank() } ?: language
            for (binary in xml.select("binary")) {
                val key = resource("binary:"+binary.id())
                runCatching { Base64.decode(binary.text(),Base64.DEFAULT) }.getOrNull()?.let { binaries[key]=it }
                binary.remove()
            }
            val fbCover = xml.selectFirst("coverpage image")?.let { it.attr("l:href").ifBlank { it.attr("xlink:href") }.ifBlank { it.attr("href") }.removePrefix("#") }
            if (coverResource == null && fbCover != null) coverResource = resource("binary:"+fbCover)
            coverResource?.takeIf { it in binaries }?.let { addImage(it,"cover") }
            for (body in xml.select("body")) {
                if (body.attr("name") in setOf("notes","comments")) {
                    body.select("section[id]").forEach { notes[anchor("book#"+it.id())] = it.text() }
                    continue
                }
                for (e in body.getAllElements()) {
                    when(e.tagName()) {
                        "title" -> { e.tagName("h2"); if(e.id().isBlank()) e.attr("id","heading-"+contents.size)
                            contents += ReaderEntry(e.text(),anchor("book#"+e.id()), (e.parents().count { it.normalName() == "section" } - 1).coerceAtLeast(0)) }
                        "section" -> e.addClass("chapter")
                        "subtitle" -> e.tagName("h3")
                        "epigraph","poem","cite","annotation" -> e.tagName("blockquote")
                        "stanza" -> e.tagName("div")
                        "text-author" -> e.tagName("p")
                        "emphasis" -> e.tagName("em")
                        "strikethrough" -> e.tagName("s")
                        "empty-line" -> e.tagName("br")
                        "v" -> e.tagName("p")
                        "image" -> { e.tagName("img"); e.attr("src",e.attr("l:href").ifBlank { e.attr("xlink:href") }.ifBlank { e.attr("href") }) }
                        "a" -> e.attr("href",e.attr("l:href").ifBlank { e.attr("xlink:href") }.ifBlank { e.attr("href") })
                    }
                }
                appendChapter(body,"book",true)
            }
        }
        "pdf","cbz" -> {
            fixed = true
            val publication = readPublication(file)
            publication.pages.forEachIndexed { index,path -> addImage(resource(path),"page-$index") }
            publication.contents.forEach { contents += ReaderEntry(it.title,"page-"+it.item) }
        }
        "html","htm" -> {
            require(file.length() < 16_000_000)
            val body = Jsoup.parse(file,null).body()
            body.select("h1,h2,h3").forEachIndexed { i,e ->
                if(e.id().isBlank()) e.attr("id","heading-"+i)
                contents += ReaderEntry(e.text(),anchor("book#"+e.id()), e.tagName().last() - '1')
            }
            appendChapter(body,"book")
        }
        "md","markdown" -> {
            require(file.length() < 16_000_000)
            val rendered = HtmlRenderer.builder().build().render(MarkdownParser.builder().build().parse(file.readText()))
            val body = Jsoup.parseBodyFragment(rendered).body()
            body.select("h1,h2,h3").forEachIndexed { i,e ->
                if(e.id().isBlank()) e.attr("id","heading-"+i)
                contents += ReaderEntry(e.text(),anchor("book#"+e.id()), e.tagName().last() - '1')
            }
            appendChapter(body,"book")
        }
        else -> {
            val publication = readPublication(file)
            val headings = publication.contents.associateBy { it.item }
            publication.blocks.forEachIndexed { i,line ->
                val id = "block-"+i
                val start = text.length
                anchors[id] = start
                headings[i]?.let { contents += ReaderEntry(it.title,id) }
                text.append(line)
                finish(start,i in headings)
            }
        }
    }
    contents.removeAll { it.title.replace(" ","").equals("CoverPage",true) || it.title.isBlank() }
    require(blocks.any { it.image?.id != "cover" }) { "Publication contains no readable content" }
    return ReaderBook(text.toString(),blocks,anchors,contents.filter { it.target in anchors },
        images,resources,binaries,notes,fixed,language)
}
