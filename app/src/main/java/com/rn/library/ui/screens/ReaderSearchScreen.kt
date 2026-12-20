package com.rn.library.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.rn.library.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

@Composable
internal fun ReaderSearchScreen(
    table: PageTable?,
    pageCount: Int,
    onBack: () -> Unit,
    onPage: (Int) -> Unit,
    onHit: (ReaderSearchHit) -> Unit
) {
    var query by rememberSaveable { mutableStateOf("") }
    var requested by remember { mutableIntStateOf(60) }
    var result by remember { mutableStateOf<ReaderSearchBatch?>(null) }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val term = query.trim()
    val page = term.toIntOrNull()?.takeIf { it in 1..pageCount }
    val numeric = term.isNotEmpty() && term.all { it in '0'..'9' }
    fun close() { keyboard?.hide(); onBack() }
    fun jump() { page?.let { keyboard?.hide(); onPage(it) } }
    BackHandler { close() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    LaunchedEffect(term, requested, table) {
        result = null
        failed = false
        if (term.isEmpty() || table == null) { busy = false; return@LaunchedEffect }
        busy = true
        try {
            delay(250)
            result = table.search(term,requested)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            failed = true
        } finally { busy = false }
    }
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton({ close() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back)) }
            Text(stringResource(R.string.reader_search), style = MaterialTheme.typography.titleLarge)
        }
        OutlinedTextField(query, {
            query = it
            requested = 60
        }, modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).focusRequester(focus),
            singleLine = true, placeholder = { Text(stringResource(R.string.reader_search_hint)) },
            leadingIcon = { Icon(Icons.Default.Search, null) },
            trailingIcon = {
                if (query.isNotEmpty()) IconButton({ query = ""; requested = 60 }) {
                    Icon(Icons.Default.Close, stringResource(R.string.reader_search_clear))
                }
            }, keyboardOptions = KeyboardOptions(imeAction = if (page != null) ImeAction.Go else ImeAction.Search),
            keyboardActions = KeyboardActions(onGo = { jump() }, onSearch = { keyboard?.hide() }))
        if (page != null) {
            Button({ jump() }, Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
                Text(stringResource(R.string.reader_search_go_page, page))
            }
        } else if (numeric && pageCount > 0) {
            Text(stringResource(R.string.reader_search_page_range, pageCount), Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 8.dp))
        val found = result
        when {
            term.isEmpty() -> Text(stringResource(R.string.reader_search_help), Modifier.padding(24.dp))
            failed -> Text(stringResource(R.string.reader_search_error), Modifier.padding(24.dp))
            found != null && !found.hasText -> Text(stringResource(R.string.reader_search_no_text), Modifier.padding(24.dp))
            found != null && found.total == 0 -> Text(stringResource(R.string.reader_search_empty), Modifier.padding(24.dp))
            found != null -> {
                Text(stringResource(R.string.reader_search_results, found.total), Modifier.padding(16.dp),
                    style = MaterialTheme.typography.labelLarge)
                LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                    items(found.items, key = { it.start }) { hit ->
                        Column(Modifier.fillMaxWidth().clickable { keyboard?.hide(); onHit(hit) }.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (pageCount > 0) Text(stringResource(R.string.reader_page_number, hit.page), style = MaterialTheme.typography.labelLarge)
                            Text(hit.text, style = MaterialTheme.typography.bodyMedium)
                        }
                        HorizontalDivider()
                    }
                    if (found.items.size < found.total) item {
                        TextButton({ requested += 60 }, Modifier.fillMaxWidth(), enabled = !busy) {
                            Text(stringResource(R.string.reader_search_more))
                        }
                    }
                }
            }
        }
    }
}
