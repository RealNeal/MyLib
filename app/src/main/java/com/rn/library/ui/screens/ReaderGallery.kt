package com.rn.library.ui.screens

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.rn.library.R
import com.rn.library.data.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

@Composable
internal fun ReaderPicture(file: File,book: ReaderBook,item: ReaderIllustration,limit: Int,fitWidth: Boolean = false) {
    var failed by remember(file,item,limit) { mutableStateOf(false) }
    val image by produceState<Bitmap?>(null,file,item,limit) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val bytes = readReaderResource(file,book,item.resource) ?: return@runCatching null
                val options = BitmapFactory.Options().apply { inJustDecodeBounds = true; inSampleSize = 1 }
                BitmapFactory.decodeByteArray(bytes,0,bytes.size,options)
                while (maxOf(options.outWidth,options.outHeight)/options.inSampleSize > limit) options.inSampleSize *= 2
                options.inJustDecodeBounds = false
                BitmapFactory.decodeByteArray(bytes,0,bytes.size,options)
            }.getOrNull()
        }
        failed = value == null
    }
    val bitmap = image
    when {
        bitmap != null -> {
            val scroll = if (fitWidth) Modifier.verticalScroll(rememberScrollState()).fillMaxWidth()
                .aspectRatio(bitmap.width.toFloat()/bitmap.height) else Modifier.fillMaxSize()
            Image(bitmap.asImageBitmap(),stringResource(R.string.reader_illustrations),scroll,contentScale=ContentScale.Fit)
        }
        failed -> Text(stringResource(R.string.reader_load_failed))
        else -> CircularProgressIndicator()
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ReaderGallery(file: File,book: ReaderBook,id: String,visible: Set<String>,pages: Map<String,Int>,
    onReveal: (String) -> Unit,onClose: () -> Unit,onJump: (String) -> Unit) {
    val items = book.illustrations
    if (items.isEmpty()) return
    val state = rememberPagerState(initialPage=items.indexOfFirst { it.id==id }.coerceAtLeast(0)) { items.size }
    val current = items[state.currentPage]
    var zoom by remember(current) { mutableFloatStateOf(1f) }
    var pan by remember(current) { mutableStateOf(Offset.Zero) }
    BackHandler { if (zoom > 1f) { zoom=1f;pan=Offset.Zero } else onClose() }
    Surface(Modifier.fillMaxSize(),color=Color.Black,contentColor=Color.White) {
        Column(Modifier.fillMaxSize().systemBarsPadding()) {
            Row(Modifier.fillMaxWidth().padding(start=16.dp),verticalAlignment=Alignment.CenterVertically) {
                Text(stringResource(R.string.reader_page_progress,state.currentPage+1,items.size),Modifier.weight(1f))
                if (zoom > 1f) TextButton(onClick = { zoom = 1f; pan = Offset.Zero }) {
                    Text("100 %", color = Color.White)
                }
                IconButton(onClick=onClose) { Icon(Icons.Default.Close,stringResource(R.string.back)) }
            }
            HorizontalPager(state,Modifier.fillMaxWidth().weight(1f),userScrollEnabled=zoom<=1f) { index ->
                val item=items[index]
                val active = item == current
                val transform = rememberTransformableState { factor,delta,_ ->
                    if (active) {
                        zoom = (zoom * factor).coerceIn(1f,5f)
                        pan = if (zoom == 1f) Offset.Zero else pan + delta
                    }
                }
                Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center) {
                    if (item.id in visible) {
                        Box(Modifier.fillMaxSize().transformable(state=transform,canPan={ zoom > 1f })
                            .pointerInput(item) {
                                detectTapGestures(onDoubleTap = {
                                    zoom = if (zoom > 1f) 1f else 2f
                                    pan = Offset.Zero
                                })
                            }.graphicsLayer {
                                if (active) {
                                    scaleX=zoom;scaleY=zoom
                                    val x = size.width*(zoom-1)/2
                                    val y = size.height*(zoom-1)/2
                                    translationX=pan.x.coerceIn(-x,x)
                                    translationY=pan.y.coerceIn(-y,y)
                                }
                            },contentAlignment=Alignment.Center) { ReaderPicture(file,book,item,3000) }
                    } else Button(onClick={onReveal(item.id)}) { Text(stringResource(R.string.reader_show_illustration)) }
                }
            }
            pages[current.id]?.let { page ->
                TextButton(onClick={onJump(current.id)},modifier=Modifier.fillMaxWidth()) {
                    Text(stringResource(R.string.reader_page_number,page+1),color=Color.White)
                }
            }
        }
    }
}
