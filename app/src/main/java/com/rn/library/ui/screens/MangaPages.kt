package com.rn.library.ui.screens

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import android.view.KeyEvent
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.rn.library.data.ReaderBook
import com.rn.library.data.readReaderResource
import kotlinx.coroutines.*
import java.io.File
import java.util.zip.ZipFile
import kotlin.math.max
import kotlin.math.min

private data class MangaBitmap(val bitmap: Bitmap, val originalWidth: Int, val originalHeight: Int)

/** Cache is scoped to the open reader. Streams are reopened for bounds and sampled decoding. */
private class MangaImageStore(private val file: File, private val book: ReaderBook) {
    private val cache = object : LruCache<Int, MangaBitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: Int, value: MangaBitmap) = value.bitmap.allocationByteCount
    }
    // LruCache.get is thread-safe. Never wait for another page's decode on the UI thread.
    fun cached(index: Int): MangaBitmap? = cache.get(index)

    @Synchronized fun load(index: Int): MangaBitmap {
        cache.get(index)?.let { return it }
        val item = book.illustrations[index]
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        fun decode(): Bitmap? {
            if (file.extension.equals("cbz", true)) return ZipFile(file).use { zip ->
                val entry = zip.getEntry(book.resources[item.resource]) ?: error("Страница отсутствует в архиве")
                zip.getInputStream(entry).use { BitmapFactory.decodeStream(it, null, options) }
            }
            val data = readReaderResource(file, book, item.resource) ?: error("Не удалось прочитать страницу")
            return BitmapFactory.decodeByteArray(data, 0, data.size, options)
        }
        decode()
        val width = options.outWidth
        val height = options.outHeight
        check(width > 0 && height > 0) { "Повреждённое изображение" }
        options.inSampleSize = 1
        while (width.toLong() / options.inSampleSize * (height / options.inSampleSize) > 2_500_000L ||
            max(width, height) / options.inSampleSize > 8192) options.inSampleSize *= 2
        options.inJustDecodeBounds = false
        return MangaBitmap(checkNotNull(decode()) { "Не удалось декодировать страницу" }, width, height)
            .also { cache.put(index, it) }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun MangaPages(file: File, book: ReaderBook, cursor: ReadingCursor, appearance: ReaderAppearance,
    background: Color, ink: Color, active: Boolean, onMenu: () -> Unit, pageArea: Modifier) {
    val table = cursor.table ?: return
    val extra = appearance.extra
    val vertical = extra.mangaMode in setOf("vertical", "webtoon")
    val webtoon = extra.mangaMode == "webtoon"
    val rtl = extra.mangaMode == "rtl"
    val landscape = LocalConfiguration.current.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
    val step = if (!vertical && table.layout.metrics.spread) 2 else 1
    val page = cursor.page - cursor.page % step
    val store = remember(file, book) { MangaImageStore(file, book) }
    val focus = remember { FocusRequester() }
    var zoomed by remember(page, vertical) { mutableStateOf(false) }
    LaunchedEffect(page, vertical, active) { zoomed = false; if (active) focus.requestFocus() }
    LaunchedEffect(page, store, step) {
        delay(120)
        // Only one neighbour; optional decoding never retains an entire chapter.
        val next = page + step
        if (next < book.illustrations.size) withContext(Dispatchers.IO) {
            try {
                store.load(next)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                android.util.Log.w("MangaReader", "Prefetch failed", error)
            }
        }
    }
    fun turn(forward: Boolean) { cursor.go((page + if (forward) step else -step).coerceIn(table.pages.indices)) }
    val turnNow by rememberUpdatedState<(Boolean) -> Unit> { turn(it) }
    val menuNow by rememberUpdatedState(onMenu)
    Box(Modifier.fillMaxSize().background(background).focusRequester(focus).onPreviewKeyEvent {
        val event = it.nativeKeyEvent
        val down = event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN
        if (!active || !extra.keysEnabled || (!down && event.keyCode != KeyEvent.KEYCODE_VOLUME_UP)) false
        else {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) turn(appearance.volumeForward(down))
            true
        }
    }.focusable()) {
        @Composable fun pageImage(index: Int, modifier: Modifier, interactive: Boolean, continuous: Boolean = false) {
            var failure by remember(index, store) { mutableStateOf<String?>(null) }
            var retry by remember(index) { mutableIntStateOf(0) }
            val existing = remember(store, index, retry) { store.cached(index) }
            val image by produceState<MangaBitmap?>(existing, store, index, retry) {
                failure = null
                if (existing != null) {
                    value = existing
                    return@produceState
                }
                try {
                    value = withContext(Dispatchers.IO) { store.load(index) }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    failure = error.message ?: "Ошибка изображения"
                }
            }
            val decoded = image
            if (decoded == null) {
                Box(modifier.then(if (continuous) Modifier.height(240.dp) else Modifier), contentAlignment = Alignment.Center) {
                    if (failure == null) CircularProgressIndicator(color = ink)
                    else Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(failure.orEmpty(), color = ink)
                        TextButton(onClick = { retry++ }) { Text("Повторить", color = ink) }
                    }
                }
            } else {
                val ratio = decoded.originalWidth.toFloat() / decoded.originalHeight
                val widthBased = continuous && (webtoon || extra.imageScale == "width")
                val sized = if (widthBased) modifier.aspectRatio(ratio) else modifier
                BoxWithConstraints(sized.clipToBounds().background(background)) {
                    val density = LocalDensity.current
                    val width = with(density) { maxWidth.toPx() }
                    val height = with(density) { maxHeight.toPx() }
                    val fit = min(width / decoded.originalWidth, height / decoded.originalHeight).coerceAtLeast(.0001f)
                    val base = if (widthBased) fit else when (extra.imageScale) {
                        "width" -> width / decoded.originalWidth
                        "height" -> height / decoded.originalHeight
                        "fill" -> max(width / decoded.originalWidth, height / decoded.originalHeight)
                        "original" -> 1f
                        else -> fit
                    }
                    var zoom by remember(index, extra.imageScale, width, height) { mutableFloatStateOf(1f) }
                    var pan by remember(index, extra.imageScale, width, height) { mutableStateOf(Offset.Zero) }
                    fun clamp(value: Offset): Offset {
                        val x = max(0f, (decoded.originalWidth * base * zoom - width) / 2f)
                        val y = max(0f, (decoded.originalHeight * base * zoom - height) / 2f)
                        return Offset(value.x.coerceIn(-x, x), value.y.coerceIn(-y, y))
                    }
                    val overflowX = decoded.originalWidth * base > width + 1
                    val overflowY = decoded.originalHeight * base > height + 1
                    LaunchedEffect(zoom, overflowX, interactive) {
                        if (interactive && !continuous) zoomed = zoom > 1f || overflowX
                    }
                    val transform = rememberTransformableState { factor, delta, _ ->
                        zoom = (zoom * factor).coerceIn(1f, 5f)
                        pan = clamp(pan + delta)
                    }
                    val gestures = if (interactive && extra.gestures) Modifier.transformable(transform,
                        canPan = { zoom > 1f || overflowX || overflowY }) else Modifier
                    val taps = if (!interactive) Modifier else Modifier.pointerInput(index, extra.edge, rtl, extra.gestures, extra.imageScale, width, height) {
                        detectTapGestures(onDoubleTap = if (extra.gestures) ({
                            zoom = if (zoom > 1f) 1f else 2f
                            pan = Offset.Zero
                        }) else null, onTap = { point ->
                            when {
                                continuous || zoom > 1f -> menuNow()
                                point.x < size.width * extra.edge -> turnNow(rtl)
                                point.x > size.width * (1f - extra.edge) -> turnNow(!rtl)
                                else -> menuNow()
                            }
                        })
                    }
                    Box(Modifier.fillMaxSize().then(gestures).then(taps)) {
                        Image(decoded.bitmap.asImageBitmap(), "Страница ${index + 1}", Modifier.fillMaxSize().graphicsLayer {
                            scaleX = base / fit * zoom
                            scaleY = scaleX
                            val offset = clamp(pan)
                            translationX = offset.x
                            translationY = offset.y
                        }, contentScale = ContentScale.Fit)
                    }
                }
            }
        }
        if (vertical) {
            val state = rememberLazyListState(cursor.page, cursor.scrollPx)
            TrackReaderScroll(state, cursor, table, extra.duration, uniformPages = !webtoon && extra.imageScale != "width")
            LazyColumn(Modifier.fillMaxSize().then(pageArea), state = state, userScrollEnabled = active && extra.gestures,
                verticalArrangement = Arrangement.spacedBy(if (webtoon) 0.dp else extra.pageGap.dp)) {
                items(table.pages.size, key = { it }) { index ->
                    val widthBased = webtoon || extra.imageScale == "width"
                    pageImage(index, if (widthBased) Modifier.fillMaxWidth() else Modifier.fillParentMaxSize(), active, true)
                }
            }
        } else {
            InteractiveReaderPages(page, table.pages.size, step, rtl, appearance.mode, extra.duration,
                active, { cursor.go(it) }, extra.edge, onMenu, gestures = extra.gestures && !zoomed) { index, modifier, interactive ->
                val sheet = modifier.background(background).then(pageArea)
                if (step == 1) pageImage(index, sheet, interactive)
                else Row(sheet, horizontalArrangement = Arrangement.spacedBy(extra.pageGap.dp)) {
                    val indices = if (rtl) listOf(index + 1, index) else listOf(index, index + 1)
                    indices.forEach { side ->
                        val slot = Modifier.weight(1f).fillMaxHeight()
                        if (side in table.pages.indices) pageImage(side, slot, interactive) else Spacer(slot)
                    }
                }
            }
        }
    }
}
