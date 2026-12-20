package com.rn.library.ui.screens

import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rn.library.R
import com.rn.library.data.LocalPublication
import com.rn.library.data.Work
import com.rn.library.data.publicationImage
import com.rn.library.data.readPublication
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import kotlin.math.roundToInt

// Independent of WebView. Use the original local reader's paragraphs or fixed pages.
@Composable
internal fun SimpleReader(
    file: File, identity: String, prefs: SharedPreferences, work: Work,
    background: Color, foreground: Color, size: Float, spacing: Float, margin: Float,
    onBack: () -> Unit, onProgressSave: (Work,Boolean) -> Boolean
) {
    val publication by produceState<LocalPublication?>(null, file) {
        value = withContext(Dispatchers.IO) {
            runCatching { readPublication(file) }
                .onFailure { Log.e("Reader", "Cannot read local publication", it) }
                .getOrElse { LocalPublication() }
        }
    }
    val data = publication
    val count = data?.let { it.blocks.size + it.pages.size } ?: 0
    val locationKey = "$identity:location"
    val saved = remember(identity) {
        runCatching { JSONObject(prefs.getString(locationKey,work.readerLocation).orEmpty()) }
            .getOrElse { JSONObject() }
    }
    val ratio = saved.optDouble("ratio",work.readerProgress?.toDouble() ?: 0.0)
        .takeIf { it.isFinite() }?.coerceIn(0.0,1.0) ?: 0.0
    // Create the scroll state only after the actual item count is known.
    val state = if (count > 0) rememberLazyListState(
        initialFirstVisibleItemIndex = (ratio * (count - 1)).roundToInt(),
        initialFirstVisibleItemScrollOffset = saved.optInt("offset",0).coerceAtLeast(0)
    ) else null
    val ranges = remember(data) {
        chapterRanges(data?.contents.orEmpty().map { ChapterHeading(it.item,it.title) },count)
    }
    val chapters = rememberChapterProgress(work,identity+":simple",prefs,ranges,onProgressSave)
    LaunchedEffect(state,chapters) {
        if (state == null) return@LaunchedEffect
        var previous = state.firstVisibleItemIndex
        snapshotFlow { state.firstVisibleItemIndex }.collect { index ->
            if (index > previous) chapters.read(previous,index)
            previous = index
        }
    }
    fun close() {
        if (state == null || count == 0) {
            onBack()
            return
        }
        val index = state.firstVisibleItemIndex
        val offset = state.firstVisibleItemScrollOffset
        if (state.layoutInfo.totalItemsCount > 0 && !state.canScrollForward) chapters.read(index,count)
        if (!chapters.dirty && index == (ratio * (count - 1)).roundToInt() && offset == saved.optInt("offset",0)) {
            onBack()
            return
        }
        val progress = index.toFloat() / (count - 1).coerceAtLeast(1)
        val location = JSONObject().put("version",3).put("ratio",progress).put("offset",offset).toString()
        prefs.edit().putString(locationKey,location).apply()
        if (onProgressSave(chapters.updatedWork().copy(readerProgress=progress,readerLocation=location),true)) chapters.save()
    }
    BackHandler { close() }
    Box(Modifier.fillMaxSize().background(background)) {
        if (data == null || state == null) {
            Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center) {
                if (data == null) CircularProgressIndicator(color=foreground)
                else Text(stringResource(R.string.reader_load_failed),color=foreground)
            }
        } else {
            val fontSize = size.coerceIn(12f,36f)
            LazyColumn(Modifier.fillMaxSize().windowInsetsPadding(readingInsets(footer = false)),state=state,
                contentPadding=PaddingValues(horizontal=margin.dp),
                verticalArrangement=Arrangement.spacedBy(10.dp)) {
                items(data.blocks.size) { i ->
                    Text(data.blocks[i],color=foreground,fontSize=fontSize.sp,
                        lineHeight=(fontSize * spacing.coerceIn(1f,2.2f)).sp)
                }
                items(data.pages.size) { i ->
                    val entry = data.pages[i]
                    var failed by remember(entry) { mutableStateOf(false) }
                    val image by produceState<Bitmap?>(null,file,entry) {
                        value = withContext(Dispatchers.IO) {
                            runCatching {
                                val bytes = publicationImage(file,entry) ?: return@runCatching null
                                val options = BitmapFactory.Options().apply {
                                    inJustDecodeBounds = true
                                    inSampleSize = 1
                                }
                                BitmapFactory.decodeByteArray(bytes,0,bytes.size,options)
                                while (maxOf(options.outWidth,options.outHeight) / options.inSampleSize > 2400)
                                    options.inSampleSize *= 2
                                options.inJustDecodeBounds = false
                                BitmapFactory.decodeByteArray(bytes,0,bytes.size,options)
                            }.getOrNull()
                        }
                        failed = value == null
                    }
                    Box(Modifier.fillParentMaxSize(),contentAlignment=Alignment.Center) {
                        val bitmap = image
                        if (bitmap != null) Image(bitmap.asImageBitmap(),null,Modifier.fillMaxSize())
                        else if (failed) Text(stringResource(R.string.reader_load_failed),color=foreground)
                        else CircularProgressIndicator(color=foreground)
                    }
                }
            }
        }
        IconButton(onClick = ::close, modifier = Modifier.displayCutoutPadding().size(40.dp)) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back), tint = foreground)
        }
    }
}
