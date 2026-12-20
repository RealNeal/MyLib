package com.rn.library.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.rn.library.R
import com.rn.library.data.ReaderBook
import java.io.File

@Composable
fun ReaderCollectionScreen(
    section: String, book: ReaderBook?, file: File, notes: List<ReaderNote>,
    currentOffset: Int, onImage: (String) -> Unit, pages: Map<String,Int>, revealed: Set<String>, onReveal: (String) -> Unit,
    onBack: () -> Unit, onJump: (String) -> Unit, onNoteJump: (ReaderNote) -> Unit,
    onAddNote: () -> Unit, onEditNote: (ReaderNote) -> Unit, onDeleteNote: (ReaderNote) -> Unit,
    notePage: (ReaderNote) -> Int? = { null }
) {
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    val displayed = remember(notes) { notes.sortedBy { it.start } }
    val entries = book?.contents.orEmpty()
    val current = remember(book,currentOffset) {
        entries.indices.filter { (book?.anchors?.get(entries[it].target) ?: Int.MAX_VALUE) <= currentOffset }
            .maxByOrNull { book?.anchors?.get(entries[it].target) ?: 0 } ?: -1
    }
    var collapsed by remember(book) { mutableStateOf(emptySet<Int>()) }
    val shown = remember(book,collapsed) {
        var hiddenAt = Int.MAX_VALUE
        entries.indices.filter { i ->
            val depth = entries[i].depth
            if (depth > hiddenAt) false else {
                hiddenAt = if (i in collapsed) depth else Int.MAX_VALUE
                true
            }
        }
    }
    val list = rememberLazyListState(if (section == "toc") current.coerceAtLeast(0) else 0)
    val ink=LocalContentColor.current
    val title=stringResource(when(section) {
        "notes" -> R.string.reader_notes
        "images" -> R.string.reader_illustrations
        else -> R.string.reader_toc
    })
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack,stringResource(R.string.back)) }
            Text(title,style=MaterialTheme.typography.titleLarge)
        }
        HorizontalDivider(color=ink.copy(alpha=.2f))
        LazyColumn(Modifier.weight(1f).fillMaxWidth(),state=list,contentPadding=PaddingValues(16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
            when(section) {
                "notes" -> {
                    item { OutlinedButton(onClick=onAddNote) { Text(stringResource(R.string.reader_add_note)) } }
                    items(displayed,key={it.id}) { note ->
                        OutlinedCard(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(12.dp)) {
                                notePage(note)?.let { Text(stringResource(R.string.reader_page_number, it),
                                    style=MaterialTheme.typography.labelMedium, color=ink.copy(alpha=.65f)) }
                                if(note.quote.isNotBlank()) Text(note.quote,style=MaterialTheme.typography.bodySmall)
                                Row(verticalAlignment=Alignment.CenterVertically) {
                                    Box(Modifier.size(12.dp).background(note.tint,CircleShape))
                                    Spacer(Modifier.width(10.dp))
                                    Text(note.text.ifBlank { stringResource(if (note.kind=="bookmark") R.string.reader_bookmark else R.string.reader_quote) })
                                }
                                Row(Modifier.horizontalScroll(rememberScrollState())) {
                                    TextButton({onNoteJump(note)}) {Text(stringResource(R.string.reader_go_to))}
                                    TextButton({onEditNote(note)}) {Text(stringResource(R.string.edit))}
                                    if (note.quote.isNotBlank()) {
                                        TextButton({clipboard.setText(AnnotatedString(note.quote))}) {Text(stringResource(android.R.string.copy))}
                                        TextButton({shareReaderText(context, note.quote)}) {Text(stringResource(R.string.reader_share))}
                                    }
                                    TextButton({onDeleteNote(note)}) {Text(stringResource(R.string.delete))}
                                }
                            }
                        }
                    }
                }
                "images" -> items(book?.illustrations.orEmpty(),key={it.id}) { illustration ->
                    Column {
                        Box(Modifier.fillMaxWidth().height(280.dp).clip(MaterialTheme.shapes.medium)
                            .background(ink.copy(alpha=.1f)).clickable { if (illustration.id in revealed) onImage(illustration.id) else onReveal(illustration.id) },contentAlignment=Alignment.Center) {
                            if(illustration.id in revealed) {
                                if (book != null) ReaderPicture(file,book,illustration,900)
                            } else {
                                androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
                                    val random=kotlin.random.Random(57)
                                    repeat(600) {drawCircle(ink.copy(alpha=.2f),1f+random.nextFloat()*2f,
                                        androidx.compose.ui.geometry.Offset(random.nextFloat()*size.width,random.nextFloat()*size.height))}
                                }
                                Text(stringResource(R.string.reader_show_illustration),Modifier.background(MaterialTheme.colorScheme.surface).padding(10.dp))
                            }
                        }
                        pages[illustration.id]?.let {page ->
                            TextButton({onJump(illustration.id)}) {Text(stringResource(R.string.reader_page_number,page+1))}
                        }
                    }
                }
                else -> items(shown,key={it}) { i ->
                    val entry = entries[i]
                    val branch = (entries.getOrNull(i+1)?.depth ?: -1) > entry.depth
                    Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium)
                        .background(ink.copy(alpha=if (current == i) .16f else .045f))
                        .clickable { onJump(entry.target) }.heightIn(min=52.dp)
                        .padding(start=(entry.depth.coerceIn(0,6)*12).dp,end=12.dp),
                        verticalAlignment=Alignment.CenterVertically) {
                        if (branch) IconButton(onClick={
                            collapsed = if (i in collapsed) collapsed-i else collapsed+i
                        }) {
                            Icon(if (i in collapsed) Icons.Default.ChevronRight else Icons.Default.ExpandMore,
                                stringResource(if (i in collapsed) R.string.reader_expand else R.string.reader_collapse))
                        } else Spacer(Modifier.width(16.dp))
                        Text(entry.title,Modifier.weight(1f).padding(top=8.dp,bottom=8.dp,end=12.dp))
                        pages[entry.target]?.let { Text((it+1).toString(),color=ink.copy(alpha=.7f)) }
                    }
                }
            }
            val empty = when(section) {"notes" -> displayed.isEmpty();"images" -> book?.illustrations.isNullOrEmpty();else -> book?.contents.isNullOrEmpty()}
            if(empty) item {Text(stringResource(R.string.reader_section_empty))}
        }
    }
}
