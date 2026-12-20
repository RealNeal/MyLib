package com.rn.library.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import com.rn.library.R

internal val markColors = listOf(Color(0xffffc044),Color(0xff65cd89),Color(0xff54afff),Color(0xffff7993),Color(0xffb086ff))
internal val ReaderNote.tint get() = markColors.getOrElse(color) { markColors.first() }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MarkEditor(note: ReaderNote,onClose: () -> Unit,onSave: (ReaderNote) -> Unit,onDelete: (() -> Unit)?) {
    var draft by remember(note) { mutableStateOf(note) }
    val bookmark = note.kind == "bookmark"
    val passage = note.quote.isNotBlank()
    ModalBottomSheet(onDismissRequest=onClose,containerColor=MaterialTheme.colorScheme.surface,
        contentColor=MaterialTheme.colorScheme.onSurface) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).imePadding().navigationBarsPadding().padding(16.dp),
            verticalArrangement=Arrangement.spacedBy(12.dp)) {
            Text(stringResource(if (bookmark) R.string.reader_bookmark else if (passage) R.string.reader_quote else R.string.reader_notes),
                style=MaterialTheme.typography.titleLarge)
            if (passage) Text(note.quote,maxLines=5)
            if (bookmark || passage) {
                val names = listOf(R.string.reader_gold,R.string.reader_green,R.string.reader_blue,R.string.reader_pink,R.string.reader_violet)
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly) {
                    markColors.forEachIndexed { index,color ->
                        val label = stringResource(names[index])
                        Box(Modifier.size(44.dp).clip(CircleShape).background(color)
                            .semantics { contentDescription=label; selected=draft.color==index }
                            .clickable { draft=draft.copy(color=index) },contentAlignment=Alignment.Center) {
                            if (draft.color==index) Icon(Icons.Default.Check,null,tint=Color.Black)
                        }
                    }
                }
            }
            if (passage && note.start >= 0) {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    for ((key,label) in listOf("highlight" to R.string.reader_highlight,"underline" to R.string.reader_underline,
                        "quote" to R.string.reader_quote)) {
                        FilterChip(draft.kind==key,{draft=draft.copy(kind=key)},label={Text(stringResource(label))})
                    }
                }
            }
            OutlinedTextField(draft.text,{draft=draft.copy(text=it)},modifier=Modifier.fillMaxWidth(),
                label={Text(stringResource(if (bookmark) R.string.reader_caption else R.string.reader_comment))},
                minLines=if(bookmark) 1 else 2,maxLines=5)
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                if (onDelete!=null) TextButton(onClick=onDelete) { Text(stringResource(R.string.delete)) }
                Button(onClick={onSave(draft.copy(text=draft.text.trim()))},enabled=bookmark || passage || draft.text.isNotBlank()) {
                    Text(stringResource(R.string.save))
                }
            }
        }
    }
}

internal fun shareReaderText(context: android.content.Context, text: String) {
    val send = android.content.Intent(android.content.Intent.ACTION_SEND)
        .setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, text)
    context.startActivity(android.content.Intent.createChooser(send, context.getString(R.string.reader_share)))
}
