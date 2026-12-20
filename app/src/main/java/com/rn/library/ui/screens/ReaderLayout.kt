package com.rn.library.ui.screens

import android.graphics.Paint
import android.graphics.Typeface
import android.os.Build
import android.text.Layout
import android.text.SpannableString
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.LeadingMarginSpan
import android.text.style.StyleSpan
import android.text.style.UnderlineSpan
import android.util.LruCache
import com.rn.library.data.ReaderBook
import com.rn.library.data.ReaderIllustration
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.util.Locale
import kotlin.math.roundToInt

internal data class ReaderMetrics(
    val width: Int, val height: Int, val font: Typeface, val size: Float, val spacing: Float,
    val indent: Float, val gap: Float, val justify: Boolean, val hyphenate: Boolean,
    val chapterBreak: Boolean,
    val weight: Int = 400, val letters: Float = 0f, val headingFont: Typeface? = null, val spread: Boolean = false,
    val fontName: String = "", val headingName: String = ""
)

internal data class PageSlice(val block: Int, val top: Int, val bottom: Int, val y: Int)
internal class BookPage(val start: Int, val slices: List<PageSlice>, val image: ReaderIllustration? = null)

// Keep only recent Android layouts. The page table contains offsets and line bounds,
// never a bitmap or a rendered copy of the book.
internal class NativeBookLayout(val book: ReaderBook, val metrics: ReaderMetrics) {
    private val cache = LruCache<Int, StaticLayout>(64)
    private val locale = Locale.forLanguageTag(book.language).takeIf { it.language.isNotBlank() } ?: Locale.getDefault()
    fun paragraph(index: Int): StaticLayout {
        cache.get(index)?.let { return it }
        val block = book.blocks[index]
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            val face = if (block.heading) metrics.headingFont ?: metrics.font else metrics.font
            val weight = if (block.heading) maxOf(700,metrics.weight) else metrics.weight
            typeface = face
            letterSpacing = metrics.letters
            textSize = metrics.size * if (block.heading) 1.18f else 1f
            val variable = Build.VERSION.SDK_INT >= 26 && setFontVariationSettings("'wght' $weight")
            if (!variable && weight > 400) {
                style = Paint.Style.FILL_AND_STROKE
                strokeWidth = textSize * ((weight - 400) / 10000f)
                strokeJoin = Paint.Join.ROUND
            }
            textLocale = locale
        }
        val text = SpannableString(book.text.substring(block.start,block.end))
        if (!block.heading && metrics.indent > 0) {
            text.setSpan(LeadingMarginSpan.Standard((metrics.indent * metrics.size).roundToInt().coerceAtMost(metrics.width/2),0),
                0,text.length,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        for (run in block.runs) {
            if (run.style != 0) text.setSpan(StyleSpan(run.style),run.start-block.start,run.end-block.start,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            if (run.link != null) text.setSpan(UnderlineSpan(),run.start-block.start,run.end-block.start,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        val layout = StaticLayout.Builder.obtain(text,0,text.length,paint,metrics.width)
            .setIncludePad(true).setLineSpacing(0f,metrics.spacing)
            .setAlignment(if (block.heading) Layout.Alignment.ALIGN_CENTER else Layout.Alignment.ALIGN_NORMAL)
            .setBreakStrategy(if (metrics.hyphenate) Layout.BREAK_STRATEGY_HIGH_QUALITY else Layout.BREAK_STRATEGY_SIMPLE)
            .setHyphenationFrequency(if (metrics.hyphenate) Layout.HYPHENATION_FREQUENCY_NORMAL else Layout.HYPHENATION_FREQUENCY_NONE)
            .apply {
                if (Build.VERSION.SDK_INT >= 26 && metrics.justify && !block.heading)
                    setJustificationMode(Layout.JUSTIFICATION_MODE_INTER_WORD)
            }.build()
        cache.put(index,layout)
        return layout
    }

    // Give the viewport a real, navigable section while the global page numbers
    // are being computed. A separate engine owns the background StaticLayouts.
    suspend fun window(offset: Int): PageTable {
        val found = book.blocks.binarySearchBy(offset) { it.start }
        val index = if (found >= 0) found else (-found - 2).coerceIn(book.blocks.indices)
        // Starting at a nearby chapter break gives the same lines as the final layout.
        // Bound the look-behind for books with very long or missing chapters.
        val chapter = if (metrics.chapterBreak) book.contents.asSequence()
            .mapNotNull { book.anchors[it.target] }.filter { it <= offset }.maxOrNull() else null
        val chapterBlock = chapter?.let { book.blocks.binarySearchBy(it) { block -> block.start } }
        // Include enough short paragraphs behind the anchor for an immediate reverse turn.
        val charsPerPage = ((metrics.width / metrics.size) * (metrics.height / metrics.size) * 1.6f).toInt()
        var from = chapterBlock?.takeIf { it >= 0 && index - it in 4..48 } ?: (index - 12).coerceAtLeast(0)
        while (from > 0 && index - from < 64 && offset - book.blocks[from].start < charsPerPage) from--
        val pages = ArrayList<BookPage>()
        var following = 0
        var limited = false
        visitPages(from) { page ->
            pages.add(page)
            if (page.start > offset) following++
            limited = following >= 8
            !limited
        }
        check(pages.isNotEmpty())
        return PageTable(this, pages, complete = from == 0 && !limited)
    }

    suspend fun warm(pages: List<BookPage>, indices: IntRange) {
        for (i in indices) {
            val page = pages.getOrNull(i) ?: continue
            for (piece in page.slices) {
                currentCoroutineContext().ensureActive()
                paragraph(piece.block)
            }
        }
    }

    suspend fun paginate(): PageTable {
        val pages = ArrayList<BookPage>()
        visitPages(0) { pages.add(it) }
        check(pages.isNotEmpty())
        return PageTable(this,pages)
    }

    private suspend fun visitPages(from: Int, emit: (BookPage) -> Boolean) {
        val chapters = book.contents.mapNotNull { book.anchors[it.target] }.toHashSet()
        var slices = mutableListOf<PageSlice>()
        var start = 0
        var y = 0
        fun flush(): Boolean {
            if (slices.isEmpty()) return true
            val page = BookPage(start,slices)
            slices = mutableListOf()
            y = 0
            return emit(page)
        }
        for (i in from..book.blocks.lastIndex) {
            val block = book.blocks[i]
            currentCoroutineContext().ensureActive()
            if (block.image != null) {
                if (!flush() || !emit(BookPage(block.start,emptyList(),block.image))) return
                continue
            }
            if (metrics.chapterBreak && block.start in chapters && !flush()) return
            val layout = paragraph(i)
            var line = 0
            while (line < layout.lineCount) {
                val top = layout.getLineTop(line)
                if (y != 0 && y + layout.getLineBottom(line) - top > metrics.height && !flush()) return
                if (slices.isEmpty()) start = block.start + layout.getLineStart(line)
                var end = line + 1
                while (end < layout.lineCount && y + layout.getLineBottom(end) - top <= metrics.height) end++
                val bottom = layout.getLineBottom(end - 1)
                slices.add(PageSlice(i,top,bottom,y))
                y += bottom - top + (metrics.gap * metrics.size).roundToInt()
                line = end
                if (line < layout.lineCount && !flush()) return
            }
        }
        flush()
    }
}

internal class PageTable(val layout: NativeBookLayout, val pages: List<BookPage>, val complete: Boolean = true) {
    val book get() = layout.book
    fun pageAt(offset: Int): Int {
        val i = pages.binarySearchBy(offset) { it.start }
        return if (i >= 0) i else (-i-2).coerceIn(pages.indices)
    }
    val targets: Map<String, Int> = if (!complete) emptyMap() else buildMap {
        for (entry in book.contents) book.anchors[entry.target]?.let { put(entry.target,pageAt(it)) }
        for (entry in book.illustrations) book.anchors[entry.id]?.let { put(entry.id,pageAt(it)) }
    }
    val first = pages.indexOfFirst { it.image == null }.coerceAtLeast(0)
    private val chapters = book.contents.mapNotNull { entry ->
        book.anchors[entry.target]?.let { it to entry.target }
    }.sortedBy { it.first }

    fun progress(offset: Int, page: Int): Float =
        if (complete) page.toFloat() / pages.lastIndex.coerceAtLeast(1)
        else offset.toFloat() / book.text.lastIndex.coerceAtLeast(1)

    fun location(offset: Int): String {
        val p = pageAt(offset)
        val found = chapters.binarySearchBy(offset) { it.first }
        val chapter = chapters.getOrNull(if (found >= 0) found else -found - 2)
        return JSONObject().put("version",4).put("offset",offset).put("page",p)
            .put("chapter",chapter?.second.orEmpty()).put("within",offset-(chapter?.first ?: 0))
            .put("ratio",progress(offset, p).toDouble()).toString()
    }

    fun restore(raw: String?, progress: Float?): Int {
        val saved = runCatching { JSONObject(raw.orEmpty()) }.getOrNull()
        if (saved != null && saved.optInt("version") == 4) {
            val chapter = book.anchors[saved.optString("chapter")]
            val offset = if (chapter != null) chapter + saved.optInt("within") else saved.optInt("offset")
            return offset.coerceIn(book.text.indices)
        }
        if (saved != null && saved.optInt("version") == 3) {
            val p = book.anchors[saved.optString("id")]?.let { pageAt(it) }
            if (p != null) return pages[(p+saved.optInt("within")).coerceIn(pages.indices)].start
        }
        val ratio = saved?.optDouble("ratio",progress?.toDouble() ?: 0.0) ?: progress?.toDouble() ?: 0.0
        if (!ratio.isFinite() || ratio <= 0.0) return pages[first].start
        return pages[(ratio.coerceAtMost(1.0)*pages.lastIndex).roundToInt()].start
    }

    suspend fun search(term: String, limit: Int): ReaderSearchBatch = withContext(Dispatchers.Default) {
        val hits = ArrayList<ReaderSearchHit>()
        val pattern = term.split(Regex("\\s+")).joinToString("\\s+") { Regex.escape(it) }
        var count = 0
        if (!book.fixedPages && term.isNotBlank()) {
            for (hit in Regex(pattern,RegexOption.IGNORE_CASE).findAll(book.text)) {
                currentCoroutineContext().ensureActive()
                val a = hit.range.first
                val b = hit.range.last+1
                if (++count <= limit) hits += ReaderSearchHit(a,b,pageAt(a)+1,
                    book.text.substring((a-48).coerceAtLeast(0),(b+64).coerceAtMost(book.text.length))
                        .replace('\n',' ').replace('\uFFFC',' ').trim())
            }
        }
        ReaderSearchBatch(hits,count,book.blocks.any { it.image == null })
    }
}
