package com.rn.library.ui.screens

import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.view.KeyEvent
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rn.library.R
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.selects.select
import java.io.File
import org.json.JSONObject
import kotlin.math.roundToInt

internal class ReadingCursor {
    var table by mutableStateOf<PageTable?>(null)
    var chapters: ChapterProgress? = null
    var turning by mutableStateOf(false)
    private var jumped = false

    // Only actual forward reading consumes the previous page(s). Restoring
    // a location, reflowing, and following a link all bypass this method.
    fun readTo(nextPage: Int) {
        val map = table ?: return
        val first = if (map.layout.metrics.spread) page - page%2 else page
        if (nextPage <= first || (!map.complete && nextPage > map.pages.lastIndex)) return
        val end = map.pages.getOrNull(nextPage)?.start ?: map.book.text.length
        chapters?.read(map.pages[first].start,end)
        jumped = false
    }

    fun finishReading() {
        val map = table ?: return
        if (map.complete && !jumped && lastVisiblePage == map.pages.lastIndex) readTo(map.pages.size)
    }

    var offset by mutableIntStateOf(0)
    private val history = mutableStateListOf<Pair<Int,Int>>()
    val canReturn get() = history.isNotEmpty()
    val returnPage get() = history.lastOrNull()?.let { table?.pageAt(it.first) }
    var scrollPx by mutableIntStateOf(0)
    fun visit(target: Int, mark: IntRange? = null) {
        if (table == null) return
        if (target != offset || scrollPx != 0) {
            if (history.size >= 50) history.removeAt(0)
            history.add(offset to scrollPx)
        }
        jumped = true
        moveTo(target,mark)
    }
    fun returnToText() {
        if (history.isEmpty()) return
        val last = history.removeAt(history.lastIndex)
        jumped = true
        moveTo(last.first)
        scrollPx = last.second
    }
    var jump by mutableIntStateOf(0)
    var highlight by mutableStateOf<IntRange?>(null)
    val page get() = table?.pageAt(offset) ?: 0
    val lastVisiblePage: Int get() {
        val map = table ?: return 0
        return if (map.layout.metrics.spread) minOf(page - page%2 + 1,map.pages.lastIndex) else page
    }
    val position: ReaderPosition get() {
        val map = table ?: return ReaderPosition()
        return ReaderPosition(JSONObject(map.location(offset)).put("scroll", scrollPx).toString(), page, map.pages.size)
    }
    var animatedJump = -1
        private set
    fun moveTo(target: Int, mark: IntRange? = null) {
        val map = table ?: return
        offset = target.coerceIn(map.book.text.indices)
        scrollPx = 0
        highlight = mark
        jump++
    }
    fun go(index: Int) {
        if (index > page) readTo(index)
        table?.pages?.getOrNull(index)?.let {
            moveTo(it.start)
            animatedJump = jump
        }
    }
    fun link(target: String) { table?.book?.anchors?.get(target)?.let { visit(it) } }
}

// Only adjacent button turns animate. Restore, search and TOC jumps stay instant.
// Pause scroll feedback during a programmatic turn so it cannot overwrite the target.
@Composable
internal fun TrackReaderScroll(
    list: LazyListState, cursor: ReadingCursor, table: PageTable, duration: Int, uniformPages: Boolean = true
) {
    var handled by remember(list, table) { mutableIntStateOf(cursor.jump) }
    LaunchedEffect(cursor.jump, list, table) {
        val target = cursor.page
        val jump = cursor.jump
        val current = list.firstVisibleItemIndex
        val first = list.layoutInfo.visibleItemsInfo.firstOrNull { it.index == current }
        val animate = jump != handled && jump == cursor.animatedJump && kotlin.math.abs(target - current) == 1
        handled = jump
        // A drag cancels the child scroll, leaving the observer below alive.
        launch {
            if (animate && first != null) {
                val viewport = list.layoutInfo.viewportSize.height.coerceAtLeast(1)
                val height = first.size + list.layoutInfo.mainAxisItemSpacing
                val delta = if (target > current) height - list.firstVisibleItemScrollOffset
                    else -height - list.firstVisibleItemScrollOffset
                val time = if (duration == PAGE_TURN_MS) VERTICAL_TURN_MS else duration
                if (uniformPages || delta in 1..viewport) {
                    val ms = remainingTurnMillis(time, kotlin.math.abs(delta.toFloat()) / viewport)
                    list.animateScrollBy(delta.toFloat(), tween(ms))
                }
            }
            if (list.firstVisibleItemIndex != target || list.firstVisibleItemScrollOffset != cursor.scrollPx)
                list.scrollToItem(target, cursor.scrollPx)
        }.join()
        snapshotFlow { list.firstVisibleItemIndex to list.firstVisibleItemScrollOffset }.collect { (i, px) ->
            if (cursor.jump != jump || i !in table.pages.indices) return@collect
            cursor.scrollPx = px
            if (i != cursor.page) {
                if (i > cursor.page) cursor.readTo(i)
                cursor.offset = table.pages[i].start
                cursor.highlight = null
            }
        }
    }
}

// Reserve the status area even when immersive mode hides the system bars.
// Union keeps a notch from adding a second top margin.
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun readingInsets(footer: Boolean): WindowInsets {
    val bottom = if (footer) 26.dp else 10.dp
    return WindowInsets(top = 40.dp, bottom = bottom)
        .union(WindowInsets.statusBarsIgnoringVisibility.only(WindowInsetsSides.Top))
        .union(WindowInsets.displayCutout)
}

@Composable
internal fun rememberReaderFonts(session: ReaderSession, font: String, fontFile: File?, heading: String): Pair<Typeface, Typeface?>? {
    val context = LocalContext.current
    return key(session, font, fontFile, heading) {
        produceState<Pair<Typeface, Typeface?>?>(null) {
            var failed = false
            value = withContext(Dispatchers.IO) {
                fun load(name: String, custom: File?): Typeface? = try {
                    session.font(name) {
                        if (custom?.isFile == true) Typeface.createFromFile(custom)
                        else Typeface.createFromAsset(context.assets, "reader/fonts/" + name.replace(" ", "") + ".ttf")
                    }
                } catch (error: RuntimeException) {
                    android.util.Log.w("Reader", "Cannot load typeface: $name", error)
                    failed = true
                    null
                }
                val body = load(font, fontFile) ?: Typeface.DEFAULT
                val title = heading.takeIf { it.isNotBlank() }?.let {
                    load(it, File(File(context.filesDir, "reader_fonts"), File(it).name))
                }
                body to title
            }
            if (failed) android.widget.Toast.makeText(context, R.string.reader_font_error, android.widget.Toast.LENGTH_SHORT).show()
        }.value
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ReaderViewport(
    file: File, session: ReaderSession, cursor: ReadingCursor, saved: String?, progress: Float?,
    appearance: ReaderAppearance, background: Color, ink: Color, active: Boolean,
    faces: Pair<Typeface, Typeface?>?,
    onMenu: () -> Unit, onFootnote: (String) -> Unit, onSelect: (IntRange) -> Unit,
    notes: List<ReaderNote>, onMark: (ReaderNote) -> Unit, onImage: (String) -> Unit, onFailure: () -> Unit
) {
    val book = session.book
    val context = LocalContext.current
    val density = LocalDensity.current
    val focus = remember { FocusRequester() }
    val table = cursor.table
    val current = cursor.page
    val extra = appearance.extra
    var bounds by remember { mutableStateOf(IntSize.Zero) }
    val layouts = session.layouts
    val spread = extra.spread && appearance.mode != "scroll" && (!book.fixedPages || extra.mangaMode in setOf("ltr", "rtl")) && with(density) {
        bounds.width >= 460.dp.roundToPx() && (bounds.width > bounds.height || bounds.width >= 560.dp.roundToPx())
    }
    val gutter = with(density) { 24.dp.roundToPx() }
    val step = if (spread) 2 else 1
    val page = current - current % step
    val metrics = faces?.let { (body, headingFont) ->
        ReaderMetrics(if (spread) (bounds.width-gutter)/2 else bounds.width,bounds.height,body,with(density) { appearance.size.coerceIn(12f,36f).sp.toPx() },
            appearance.spacing.coerceIn(1f,2.2f),extra.indent,extra.gap,extra.justify,appearance.hyphenation,extra.chapterBreak,
            extra.weight,extra.letters,headingFont,spread,appearance.font,extra.headingFont)
    }
    LaunchedEffect(book, metrics) {
        if (metrics == null || metrics.width < 2 || metrics.height < 2) return@LaunchedEffect
        try {
            val memory = layouts.get(metrics)
            val engine = NativeBookLayout(book, metrics)
            val disk = if (memory == null && !book.fixedPages)
                ReaderPageCache(context.cacheDir, engine, appearance.font, extra.headingFont) else null
            var diskHit = false
            val result = memory ?: run {
                val location = runCatching { JSONObject(saved.orEmpty()) }.getOrNull()
                val initial = cursor.table == null
                val target = when {
                    !initial -> cursor.offset
                    location?.optInt("version") == 4 -> book.anchors[location.optString("chapter")]
                        ?.let { it + location.optInt("within") } ?: location.optInt("offset")
                    saved.isNullOrEmpty() && (progress ?: 0f) == 0f -> book.blocks.firstOrNull { it.image == null }?.start
                    else -> null
                }
                // On cold open a large disk index must not block drawing the current passage.
                // Keep the worker layouts independent of the visible StaticLayouts.
                val cacheRead = disk?.let { async(Dispatchers.IO) { it.read() } }
                if (target != null && !book.fixedPages) {
                    val nearby = async(Dispatchers.Default) { NativeBookLayout(book, metrics).window(target) }
                    val cachedFirst = if (cacheRead == null) null else select<PageTable?> {
                        nearby.onAwait { null }
                        cacheRead.onAwait { it }
                    }
                    if (cachedFirst != null) {
                        nearby.cancel()
                        diskHit = true
                        return@run cachedFirst
                    }
                    val window = nearby.await()
                    if (initial) {
                        cursor.offset = window.restore(saved, progress)
                        cursor.scrollPx = location?.optInt("scroll", 0)?.coerceAtLeast(0) ?: 0
                    }
                    if (initial || cursor.offset == target) cursor.table = window
                    if (window.complete) return@run window
                    if (!initial) delay(100)
                }
                val cached = cacheRead?.await()
                if (cached != null) { diskHit = true; return@run cached }
                withContext(Dispatchers.Default) { engine.paginate() }
            }
            // The reader may already have turned pages in the initial window.
            if (cursor.table == null) {
                cursor.offset = result.restore(saved,progress)
                cursor.scrollPx = runCatching { JSONObject(saved.orEmpty()).optInt("scroll", 0).coerceAtLeast(0) }.getOrDefault(0)
            }
            // Do not tear down the gesture detector while the adjacent sheet is moving.
            if (cursor.turning) snapshotFlow { cursor.turning }.first { !it }
            cursor.table = result
            if (memory == null) layouts.put(metrics, result)
            if (disk != null && !diskHit) withContext(Dispatchers.IO) { disk.write(result) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.e("Reader","Page layout failed",e)
            onFailure()
        }
    }
    // A TOC/search jump can land outside the temporary pages before indexing finishes.
    LaunchedEffect(table, cursor.jump, metrics, current) {
        if (table == null || table.complete || table.layout.metrics != metrics) return@LaunchedEffect
        val anchor = cursor.offset
        val before = current < 2 && table.pages.first().start > 0
        val after = current >= table.pages.lastIndex - 2
        if (!before && !after) return@LaunchedEffect
        try {
            val nearby = withContext(Dispatchers.Default) { NativeBookLayout(book, table.layout.metrics).window(anchor) }
            if (cursor.turning) snapshotFlow { cursor.turning }.first { !it }
            if (cursor.table === table && cursor.offset == anchor &&
                (nearby.pages.first().start != table.pages.first().start || nearby.pages.last().start != table.pages.last().start)) {
                cursor.table = nearby
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            android.util.Log.w("Reader", "Could not extend temporary layout", error)
        }
    }
    LaunchedEffect(table, page, step) {
        if (table == null || book.fixedPages) return@LaunchedEffect
        try {
            withContext(Dispatchers.Default) {
                table.layout.warm(table.pages, page + step until page + step * 2)
                table.layout.warm(table.pages, page - step until page)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            android.util.Log.w("Reader", "Page prefetch failed", error)
        }
    }
    LaunchedEffect(active,table) { if (active && table != null && !book.fixedPages) focus.requestFocus() }
    fun turn(forward: Boolean) { cursor.go(page + if (forward) step else -step) }
    val scrolling = appearance.mode == "scroll"
    val menuLabel = stringResource(R.string.reader_book_tab)
    val prev = stringResource(R.string.reader_page_previous)
    val next = stringResource(R.string.reader_page_next)
    val pageInsets = if (book.fixedPages) {
        if (extra.fullscreen) WindowInsets.displayCutout else WindowInsets.systemBars.union(WindowInsets.displayCutout)
    } else readingInsets(footer = true)
    val pageArea = Modifier.windowInsetsPadding(pageInsets)
        .padding(horizontal = if (book.fixedPages) 0.dp else maxOf(appearance.margin.dp, with(density) { appearance.size.sp.toDp() * .25f }))
    Box(Modifier.fillMaxSize().background(background).focusRequester(focus).onPreviewKeyEvent {
        val event = it.nativeKeyEvent
        val down = event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN
        if (book.fixedPages || !active || !extra.keysEnabled || (!down && event.keyCode != KeyEvent.KEYCODE_VOLUME_UP)) false
        else {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) turn(appearance.volumeForward(down))
            true
        }
    }.focusable().semantics {
        onClick(menuLabel) { onMenu(); true }
        customActions = listOf(CustomAccessibilityAction(prev) { turn(false); true },
            CustomAccessibilityAction(next) { turn(true); true })
    }, contentAlignment = Alignment.Center) {
        // Measure readable space while the turning sheet covers the whole viewport.
        Spacer(Modifier.matchParentSize().then(pageArea).onSizeChanged { bounds = it })
        if (table == null && active) {
            Box(Modifier.fillMaxSize().clickable { onMenu() }, contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = ink)
            }
        } else if (table == null) {
            CircularProgressIndicator(color = ink)
        } else if (book.fixedPages) {
            MangaPages(file, book, cursor, appearance, background, ink, active, onMenu, pageArea)
        } else key(table) {
            @Composable
            fun Show(index: Int, modifier: Modifier, interactive: Boolean = active) {
                val item = table.pages[index]
                val engine = table.layout
                fun hit(point: Offset) = engine.at(item, point)
                val pageBlocks = remember(item) { item.slices.map { book.blocks[it.block] } }
                val picture = item.image ?: pageBlocks.firstNotNullOfOrNull { it.image }
                var selection by remember(item) { mutableStateOf<IntRange?>(null) }
                val choose by rememberUpdatedState(onSelect)
                val tap by rememberUpdatedState<(Offset,Int) -> Unit> { pos,width ->
                    val offset = hit(pos)
                    val target = offset?.let { n ->
                        pageBlocks.firstNotNullOfOrNull { block ->
                            block.runs.firstOrNull { n >= it.start && n < it.end && it.link != null }?.link
                        }
                    }
                    val marked = offset?.let { n -> notes.lastOrNull { n >= it.start && n < it.end && it.kind in setOf("highlight","underline") } }
                    val local = pos.x / width.coerceAtLeast(1)
                    val x = if (spread) (local + index%2) / 2f else local
                    when {
                        target != null && target in book.footnotes -> onFootnote(book.footnotes.getValue(target))
                        target != null -> cursor.link(target)
                        marked != null -> onMark(marked)
                        scrolling || x in extra.edge..(1f-extra.edge) -> onMenu()
                        else -> turn((x > .5f) != appearance.rtl)
                    }
                }
                val input = modifier.background(background)
                    .pointerInput(item,interactive) {
                        if (interactive) detectTapGestures(onTap = { tap(it,size.width) },
                            onDoubleTap = if (picture == null || picture.id == "cover") null else ({ _: Offset -> onImage(picture.id) }))
                    }.pointerInput(item,interactive) {
                        if (!interactive || item.image != null) return@pointerInput
                        var initial: IntRange? = null
                        detectDragGesturesAfterLongPress(
                            onDragStart = { point ->
                                initial = hit(point)?.let { book.text.wordAt(it) }
                                selection = initial
                            },
                            onDragEnd = { selection?.let(choose); selection = null },
                            onDragCancel = { selection = null }
                        ) { change,_ ->
                            val a = initial
                            val b = hit(change.position)?.let { book.text.wordAt(it) }
                            if (a != null && b != null) selection = minOf(a.first,b.first)..maxOf(a.last,b.last)
                        }
                    }
                if (item.image != null) {
                    Box(input,contentAlignment=Alignment.Center) {
                        ReaderPicture(file,book,item.image,2400,appearance.fitWidth)
                    }
                } else PageText(engine,item,ink,selection ?: cursor.highlight,notes,input)
            }
            @Composable
            fun Spread(start: Int, modifier: Modifier, interactive: Boolean) {
                if (!spread) Show(start,modifier,interactive)
                else Row(modifier.background(background),horizontalArrangement=Arrangement.spacedBy(24.dp)) {
                    for (i in start..start+1) {
                        val side = Modifier.weight(1f).fillMaxHeight()
                        if (i in table.pages.indices) Show(i,side,interactive) else Spacer(side)
                    }
                }
            }
            if (scrolling) {
                val list = rememberLazyListState(initialFirstVisibleItemIndex = page)
                TrackReaderScroll(list, cursor, table, extra.duration)
                LazyColumn(Modifier.fillMaxSize().then(pageArea), state = list, userScrollEnabled = active) {
                    items(table.pages.size) { i -> Show(i,Modifier.fillParentMaxSize()) }
                }
            } else {
                InteractiveReaderPages(page, table.pages.size, step, appearance.rtl, appearance.mode,
                    extra.duration, active, { cursor.go(it) }, extra.edge, onMenu,
                    onMotion = { cursor.turning = it }) { index, modifier, interactive ->
                    Spread(index, modifier.background(background).then(pageArea), interactive)
                }
            }
        }
    }

}

private fun String.wordAt(offset: Int): IntRange? {
    fun letter(i: Int) = i in indices && (this[i].isLetterOrDigit() || this[i] in "-'’")
    var a = if (letter(offset)) offset else offset-1
    if (!letter(a)) return null
    var b = a
    while (letter(a-1)) a--
    while (letter(b+1)) b++
    return a..b
}

private fun NativeBookLayout.at(page: BookPage, point: Offset): Int? {
    val y = point.y.roundToInt()
    val piece = page.slices.firstOrNull { y >= it.y && y < it.y + it.bottom-it.top } ?: return null
    val paragraph = paragraph(piece.block)
    val line = paragraph.getLineForVertical(y-piece.y+piece.top)
    return book.blocks[piece.block].start + paragraph.getOffsetForHorizontal(line,point.x)
}

@Composable
private fun PageText(engine: NativeBookLayout,page: BookPage,ink: Color,highlight: IntRange?,notes: List<ReaderNote>,modifier: Modifier) {
    val label = remember(page) {
        val last = page.slices.last()
        val p = engine.paragraph(last.block)
        val end = engine.book.blocks[last.block].start + p.getLineEnd(p.getLineForVertical(last.bottom-1))
        engine.book.text.substring(page.start,end)
    }
    Canvas(modifier.semantics { contentDescription = label }) {
        val c = drawContext.canvas.nativeCanvas
        for (piece in page.slices) {
            val p = engine.paragraph(piece.block)
            val block = engine.book.blocks[piece.block]
            val save = c.save()
            c.translate(0f,(piece.y-piece.top).toFloat())
            // Only clip vertically between pages. Italic glyphs may overhang their advance.
            val bleed = engine.metrics.size.roundToInt()
            c.clipRect(-bleed,piece.top,p.width + bleed,piece.bottom)
            p.paint.color = ink.toArgb()
            for (note in notes) {
                if (note.start >= block.end || note.end <= block.start || note.start >= note.end) continue
                val a = maxOf(0,note.start-block.start)
                val b = minOf(p.text.length,note.end-block.start)
                val paint = Paint(Paint.ANTI_ALIAS_FLAG)
                if (note.kind == "highlight") {
                    val region = Path()
                    p.getSelectionPath(a,b,region)
                    paint.color = note.tint.copy(alpha=.46f).toArgb()
                    c.drawPath(region,paint)
                } else if (note.kind == "underline") {
                    paint.color = note.tint.toArgb()
                    paint.strokeWidth = 2.dp.toPx()
                    for (line in p.getLineForOffset(a)..p.getLineForOffset(b-1)) {
                        val left = if (a <= p.getLineStart(line)) p.getLineLeft(line) else p.getPrimaryHorizontal(a)
                        val right = if (b >= p.getLineEnd(line)) p.getLineRight(line) else p.getPrimaryHorizontal(b)
                        val y = p.getLineBaseline(line) + 3.dp.toPx()
                        c.drawLine(left,y,right,y,paint)
                    }
                }
            }
            if (highlight != null && highlight.first < block.end && highlight.last >= block.start) {
                val path = Path()
                p.getSelectionPath(maxOf(0,highlight.first-block.start),minOf(p.text.length,highlight.last+1-block.start),path)
                c.drawPath(path,Paint().apply { color = 0x88DAA535.toInt() })
            }
            p.draw(c)
            c.restoreToCount(save)
        }
    }
}
