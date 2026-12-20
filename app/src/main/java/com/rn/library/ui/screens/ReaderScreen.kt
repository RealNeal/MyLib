package com.rn.library.ui.screens

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.graphics.Typeface
import android.util.Log
import android.net.Uri
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.font.FontFamily
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.BookmarkBorder
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.rn.library.R
import com.rn.library.data.*
import com.rn.library.ui.AppSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

private tailrec fun Context.readerActivity(): Activity? = when(this) {
    is Activity -> this
    is ContextWrapper -> baseContext.readerActivity()
    else -> null
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderScreen(
    work: Work, onBack: () -> Unit, onProgressSave: (Work,Boolean) -> Boolean
) {
    val context = LocalContext.current
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val fixedDocument = work.readerFilePath?.substringAfterLast('.')?.lowercase() in setOf("cbz", "pdf")
    val prefs = remember(fixedDocument) { context.getSharedPreferences(
        if (fixedDocument) "manga_display" else "reader_display", Context.MODE_PRIVATE) }
    val file = remember(work.readerFilePath) { File(work.readerFilePath.orEmpty()) }
    val identity = remember(work.id,file) { work.id + ":" + file.name + ":" + file.length() }
    val progressPrefs = remember(identity) { context.getSharedPreferences("reader_progress",Context.MODE_PRIVATE) }
    var gallery by remember { mutableStateOf<String?>(null) }
    var selected by remember { mutableStateOf<String?>(null) }
    var collection by rememberSaveable { mutableStateOf<String?>(null) }
    var appearance by remember(prefs) {
        val defaultMode = if (prefs.getBoolean("paged", true)) "none" else "scroll"
        mutableStateOf(ReaderAppearance(
            theme = prefs.getString("theme", null) ?: "sepia",
            font = prefs.getString("font", null) ?: "Roboto",
            size = prefs.getFloat("size", AppSettings.getReaderFontSize(context)).coerceIn(12f, 36f),
            spacing = prefs.getFloat("spacing", AppSettings.getReaderLineSpacing(context)),
            margin = prefs.getFloat("margin", 20f).coerceIn(0f, 48f),
            brightness = prefs.getFloat("brightness", -1f).coerceIn(-1f, 100f),
            orientation = prefs.getString("orientation", null) ?: "auto",
            mode = prefs.getString("page_mode", null) ?: defaultMode,
            volumeKeys = if (prefs.getString("volume_keys", null) == "inverted") "inverted" else "normal",
            hyphenation = prefs.getBoolean("hyphenation", false),
            rtl = prefs.getBoolean("rtl", AppSettings.isReaderRtl(context)),
            fitWidth = AppSettings.isReaderFitWidth(context), extra = ReaderExtras.read(prefs)
        ))
    }
    val extra = appearance.extra
    val theme = appearance.theme
    val font = appearance.font
    val brightness = appearance.brightness
    val orientation = appearance.orientation
    fun applyAppearance(requested: ReaderAppearance) {
        val value = requested.copy(size = requested.size.coerceIn(12f, 36f))
        appearance = value
        value.extra.save(prefs)
        prefs.edit().putString("theme", value.theme).putString("font", value.font)
            .putBoolean("paged", value.mode != "scroll").putString("page_mode", value.mode)
            .putFloat("margin", value.margin).putFloat("brightness", value.brightness)
            .putString("orientation", value.orientation).putString("volume_keys", value.volumeKeys)
            .putBoolean("hyphenation", value.hyphenation).apply {
                if (fixedDocument || prefs.contains("size")) putFloat("size", value.size)
                if (fixedDocument || prefs.contains("spacing")) putFloat("spacing", value.spacing)
                if (fixedDocument || prefs.contains("rtl")) putBoolean("rtl", value.rtl)
            }.apply()
        if (!fixedDocument) {
            AppSettings.setReaderFontSize(context, value.size)
            AppSettings.setReaderLineSpacing(context, value.spacing)
            AppSettings.setReaderRtl(context, value.rtl)
            AppSettings.setReaderFitWidth(context, value.fitWidth)
        }
    }
    var menu by rememberSaveable { mutableStateOf(false) }
    var collapsed by rememberSaveable(fixedDocument) { mutableStateOf(prefs.getBoolean("menuCollapsed", false)) }
    fun setMenuCollapsed(next: Boolean) {
        collapsed = next
        prefs.edit().putBoolean("menuCollapsed", next).apply()
    }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var focusedControl by remember { mutableStateOf<ReaderAdjustment?>(null) }
    var searchOpen by rememberSaveable { mutableStateOf(false) }
    var editing by remember { mutableStateOf<ReaderNote?>(null) }
    var footnote by remember { mutableStateOf<String?>(null) }
    var notes by remember(identity) { mutableStateOf(readReaderNotes(progressPrefs.getString(identity+":notes",null))) }
    var reached by remember(identity) { mutableStateOf(progressPrefs.getStringSet(identity+":seen",emptySet()).orEmpty().toSet()) }
    var revealed by remember { mutableStateOf(emptySet<String>()) }
    val cursor = remember(identity) { ReadingCursor() }
    val locationKey = identity + ":location"
    val saved = remember(identity) { progressPrefs.getString(locationKey, work.readerLocation) }
    val restoredRatio = remember(saved, work.readerProgress) {
        runCatching { org.json.JSONObject(saved.orEmpty()).getDouble("ratio").toFloat() }
            .getOrNull()?.takeIf { it.isFinite() } ?: work.readerProgress ?: 0f
    }
    val pageIndex = cursor.page
    val pageCount = cursor.table?.pages?.size ?: 0
    val index = cursor.table?.targets.orEmpty()
    val loaded = cursor.table != null
    val indexed = cursor.table?.complete == true
    val lastPage = cursor.lastVisiblePage + 1
    val progressFraction = when {
        indexed -> lastPage.toFloat() / pageCount.coerceAtLeast(1)
        loaded -> cursor.table?.progress(cursor.offset, cursor.lastVisiblePage) ?: 0f
        else -> restoredRatio
    }.coerceIn(0f, 1f)
    val percentage = remember(progressFraction) {
        String.format(java.util.Locale.getDefault(), "%.1f %%", 100f * progressFraction)
    }
    val bookmark = if (!menu || !loaded) null else notes.firstOrNull { note ->
        val table = cursor.table ?: return@firstOrNull false
        note.kind == "bookmark" && note.start >= table.pages[pageIndex].start &&
            note.start < (table.pages.getOrNull(pageIndex + 1)?.start ?: if (indexed) table.book.text.length else cursor.offset + 1)
    }
    var simple by rememberSaveable(identity) { mutableStateOf(false) }
    var customFonts by remember { mutableStateOf(File(context.filesDir,"reader_fonts").listFiles()?.filter { it.isFile } ?: emptyList()) }
    val (background,foreground) = readerPalette(theme, extra)
    val landscape = LocalConfiguration.current.orientation == android.content.res.Configuration.ORIENTATION_LANDSCAPE
    val menuStyle = readerMenuStyle(theme, extra)
    val menuBackground = Color(menuStyle.menu)
    val menuForeground = Color(menuStyle.menuInk)
    val menuScheme = MaterialTheme.colorScheme.copy(
        primary=menuForeground,onPrimary=menuBackground,secondary=menuForeground,onSecondary=menuBackground,
        primaryContainer=menuForeground.copy(alpha=.15f),onPrimaryContainer=menuForeground,
        surface=menuBackground,onSurface=menuForeground,onSurfaceVariant=menuForeground,
        background=menuBackground,onBackground=menuForeground,
        secondaryContainer=menuBackground,onSecondaryContainer=menuForeground,
        outline=menuForeground.copy(alpha=.4f),outlineVariant=menuForeground.copy(alpha=.2f)
    )
    var session by remember(file,work.coverPath) { mutableStateOf<ReaderSession?>(null) }
    val book = session?.book
    LaunchedEffect(file,work.coverPath,simple) {
        if (simple) {
            session = null
            return@LaunchedEffect
        }
        session = withContext(Dispatchers.IO) {
            runCatching {
                ReaderSession.open(file, work.coverPath) {
                    val cover = work.coverPath?.takeIf { it.isNotBlank() && file.extension.lowercase() in setOf("epub","fb2","zip") }?.let { path ->
                        runCatching {
                            if(path.startsWith("content:")) context.contentResolver.openAssetFileDescriptor(Uri.parse(path),"r")?.use {
                                if (it.length in 1L..24_000_000L) it.createInputStream().use { input -> input.readBytes() } else null
                            }
                            else File(path).takeIf { it.isFile && it.length() <= 24_000_000 }?.readBytes()
                        }.getOrNull()
                    }
                    loadReaderBook(file,cover)
                }
            }.onFailure { Log.e("Reader","Cannot prepare publication",it) }.getOrNull()
        }
        if (session == null) simple = true
    }
    val customFont = customFonts.firstOrNull { it.name == font }
    val faces = session?.let {
        if (it.book.fixedPages) Typeface.DEFAULT to null
        else rememberReaderFonts(it, font, customFont, extra.headingFont)
    }
    val ranges = remember(book) {
        val publication = book
        if (publication == null) emptyList() else chapterRanges(publication.contents.mapNotNull { item ->
            publication.anchors[item.target]?.let { ChapterHeading(it,item.title,item.depth) }
        },publication.text.length)
    }
    val chapterProgress = rememberChapterProgress(work,identity,progressPrefs,ranges,onProgressSave) { updated ->
        val current = cursor.position
        if (current.location.isBlank()) updated else {
            progressPrefs.edit().putString(locationKey,current.location).apply()
            updated.copy(readerLocation = current.location,
                readerProgress = cursor.table?.progress(cursor.offset, cursor.lastVisiblePage) ?: updated.readerProgress)
        }
    }
    SideEffect { cursor.chapters = chapterProgress }
    fun saveNotes(value: List<ReaderNote>) {
        notes = value
        progressPrefs.edit().putString(identity+":notes",writeReaderNotes(value)).apply()
    }
    fun closeReader() {
        val current = cursor.position
        if (current.location.isBlank()) {
            onBack()
            return
        }
        cursor.finishReading()
        progressPrefs.edit().putString(locationKey,current.location).apply()
        val updated = chapterProgress.updatedWork().copy(readerLocation=current.location,
            readerProgress=cursor.table?.progress(cursor.offset, cursor.lastVisiblePage) ?: work.readerProgress)
        if (onProgressSave(updated,true)) chapterProgress.save()
    }
    BackHandler {
        when {
            gallery != null -> gallery = null
            selected != null -> { selected = null; cursor.highlight = null }
            editing != null -> editing = null
            footnote != null -> footnote = null
            searchOpen -> searchOpen = false
            collection != null -> collection = null
            focusedControl != null -> focusedControl = null
            menu -> menu = false
            cursor.canReturn -> cursor.returnToText()
            else -> closeReader()
        }
    }
    DisposableEffect(view) {
        val activity = context.readerActivity()
        val window = activity?.window
        val originalOrientation = activity?.requestedOrientation
        val originalBrightness = window?.attributes?.screenBrightness
        val controller = window?.let { WindowCompat.getInsetsController(it,view) }
        val originalBehavior = controller?.systemBarsBehavior
        val insets = androidx.core.view.ViewCompat.getRootWindowInsets(view)
        val statusVisible = insets?.isVisible(WindowInsetsCompat.Type.statusBars()) ?: true
        val navigationVisible = insets?.isVisible(WindowInsetsCompat.Type.navigationBars()) ?: true
        controller?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller?.hide(WindowInsetsCompat.Type.systemBars())
        onDispose {
            if(originalOrientation != null) activity?.requestedOrientation = originalOrientation
            if(originalBrightness != null && window != null) window.attributes = window.attributes.apply {screenBrightness=originalBrightness}
            controller?.systemBarsBehavior = originalBehavior ?: WindowInsetsControllerCompat.BEHAVIOR_DEFAULT
            if(statusVisible) controller?.show(WindowInsetsCompat.Type.statusBars())
            if(navigationVisible) controller?.show(WindowInsetsCompat.Type.navigationBars())
        }
    }
    LaunchedEffect(brightness,orientation) {
        context.readerActivity()?.let { activity ->
            activity.window.attributes = activity.window.attributes.apply {
                screenBrightness = if(brightness<0) -1f else (brightness/100f).coerceIn(.01f,1f)
            }
            activity.requestedOrientation = when(orientation) {
                "portrait" -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                "landscape" -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                else -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
        }
    }
    LaunchedEffect(menu,footnote,editing,selected,gallery,extra.fullscreen) {
        if(footnote == null && editing == null) context.readerActivity()?.window?.let {
            val bars = WindowCompat.getInsetsController(it,view)
            if (fixedDocument && !extra.fullscreen) bars.show(WindowInsetsCompat.Type.systemBars())
            else bars.hide(WindowInsetsCompat.Type.systemBars())
        }
    }
    if (simple) {
        SimpleReader(file, identity, progressPrefs, work, background, foreground,
            appearance.size, appearance.spacing, appearance.margin, onBack, onProgressSave)
        return
    }
    val fontPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if(uri != null) scope.launch {
            val imported = withContext(Dispatchers.IO) {
                runCatching {
                    val name = context.contentResolver.query(uri,arrayOf(OpenableColumns.DISPLAY_NAME),null,null,null)?.use {
                        if(it.moveToFirst()) it.getString(0) else null
                    } ?: "Font.ttf"
                    require(name.substringAfterLast('.').lowercase() in setOf("ttf","otf"))
                    val folder = File(context.filesDir,"reader_fonts").apply { mkdirs() }
                    val target = File(folder,UUID.randomUUID().toString()+"_"+name.replace(Regex("[^\\p{L}\\p{N}._ -]"),"_"))
                    try {
                        context.contentResolver.openInputStream(uri)!!.use { input ->
                            target.outputStream().use { output ->
                                val buffer=ByteArray(8192)
                                var total=0
                                while(true) {
                                    val count=input.read(buffer)
                                    if(count<0) break
                                    total+=count
                                    require(total<=20_000_000)
                                    output.write(buffer,0,count)
                                }
                            }
                        }
                        Typeface.createFromFile(target)
                        target
                    } catch(e: Exception) { target.delete(); throw e }
                }.getOrNull()
            }
            if(imported != null) {
                customFonts = customFonts + imported
                applyAppearance(appearance.copy(font = imported.name))
            } else Toast.makeText(context,R.string.reader_font_error,Toast.LENGTH_LONG).show()
        }
    }
    LaunchedEffect(cursor, locationKey) {
        // Avoid serializing and persisting a location on every pixel of a scroll.
        // Closing the reader and ON_STOP also save the exact current location.
        snapshotFlow { Triple(cursor.table, cursor.offset, cursor.scrollPx) }.collectLatest { (table, _, px) ->
            if (table != null) {
                if (px != 0) delay(150)
                progressPrefs.edit().putString(locationKey, cursor.position.location).apply()
            }
        }
    }
    LaunchedEffect(cursor.table, pageIndex) {
        if (!indexed) return@LaunchedEffect
        val passed = book?.illustrations.orEmpty().mapNotNull { item ->
            item.id.takeIf { (index[it] ?: Int.MAX_VALUE) < pageIndex && it !in reached }
        }
        if (passed.isNotEmpty()) {
            reached = reached + passed
            progressPrefs.edit().putStringSet(identity+":seen",reached).apply()
        }
    }
    val visibleImages = remember(book,reached,revealed,extra.spoilers) {
        if (extra.spoilers) reached + revealed else book?.illustrations.orEmpty().map { it.id }.toSet()
    }
    fun openImage(id: String) {
        revealed = revealed + id
        gallery = id
    }
    Box(Modifier.fillMaxSize().background(background)) {
        val opened = session
        val publication = opened?.book
        if (opened == null || publication == null) {
            Box(Modifier.fillMaxSize().clickable { menu = true }, contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color=foreground)
            }
        } else {
            ReaderViewport(file,opened,cursor,saved,work.readerProgress,appearance,
                background,foreground, faces = faces,
                active=(!menu || collapsed) && collection==null && editing==null && footnote==null && !searchOpen && selected==null && gallery==null,
                onMenu={menu = !menu},onFootnote={footnote=it},onSelect={ range ->
                    cursor.highlight=range
                    selected=publication.text.substring(range)
                },notes=notes,onMark={editing=it},onImage=::openImage,
                onFailure={ simple = true })
            if (theme != "custom" && extra.dim > 0) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha=extra.dim)))
        }
        if (cursor.table == null && !menu) {
            IconButton(onClick={ closeReader() },modifier=Modifier.statusBarsPadding()) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack,stringResource(R.string.back),tint=foreground)
            }
        }

        MaterialTheme(colorScheme=menuScheme) {
            CompositionLocalProvider(LocalContentColor provides menuForeground,
                LocalReaderAccent provides Color(menuStyle.accent), LocalReaderColumn provides Color(menuStyle.column)) {
                Box(Modifier.fillMaxSize()) {
                    val menuVisible = menu && collection == null && editing == null && footnote == null && !searchOpen && selected == null && gallery == null
                    if (menuVisible && !collapsed) {
                        Box(Modifier.fillMaxSize().clickable(indication = null, interactionSource = remember { MutableInteractionSource() }) {
                            if (focusedControl != null) focusedControl = null else menu = false
                        })
                    }
                    val panelModifier = Modifier.align(if (landscape) Alignment.BottomEnd else Alignment.BottomCenter)
                        .fillMaxWidth(if (landscape) .5f else 1f)
                        .layout { measurable, constraints ->
                            val limit = if (landscape) constraints.maxHeight else (constraints.maxHeight * .53f).toInt()
                            val panel = measurable.measure(constraints.copy(minHeight = 0, maxHeight = limit))
                            layout(panel.width, panel.height) { panel.placeRelative(0, 0) }
                        }
                    AnimatedVisibility(visible = menuVisible, modifier = panelModifier,
                        enter = fadeIn(tween(220)) + (if (landscape) slideInHorizontally(tween(260)) { it } else slideInVertically(tween(260)) { it }),
                        exit = fadeOut(tween(180)) + (if (landscape) slideOutHorizontally(tween(220)) { it } else slideOutVertically(tween(220)) { it })) {
                        Surface(Modifier.fillMaxWidth().clickable(enabled = focusedControl != null, indication = null,
                            interactionSource = remember { MutableInteractionSource() }) { focusedControl = null },
                            shape = androidx.compose.foundation.shape.RoundedCornerShape(topStart = 8.dp, topEnd = if (landscape) 0.dp else 8.dp),
                            color = if (focusedControl == null) menuBackground else Color.Transparent,
                            contentColor = menuForeground, tonalElevation = 0.dp, shadowElevation = if (focusedControl == null) 8.dp else 0.dp) {
                            Column(Modifier.fillMaxWidth().navigationBarsPadding()) {
                                if (focusedControl == null) Column {
                                    Row(Modifier.heightIn(min = if (landscape) 48.dp else 56.dp).padding(horizontal = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically) {
                                        val rotation by animateFloatAsState(if (collapsed) 180f else 0f, tween(220), label = "menuArrow")
                                        IconButton({ setMenuCollapsed(!collapsed) }) {
                                            Icon(Icons.Default.ExpandMore, stringResource(
                                                if (collapsed) R.string.reader_expand_menu else R.string.reader_collapse_menu),
                                                Modifier.rotate(rotation))
                                        }
                                        CompositionLocalProvider(LocalRippleConfiguration provides null) {
                                            TabRow(tab, modifier = Modifier.weight(1f), containerColor = menuBackground,
                                                contentColor = menuForeground, divider = {}) {
                                                Tab(tab == 0, { tab = 0; setMenuCollapsed(false) }, enabled = focusedControl == null,
                                                    text = { Text(stringResource(R.string.reader_book_tab)) },
                                                    selectedContentColor = menuForeground, unselectedContentColor = menuForeground.copy(alpha = .65f))
                                                Tab(tab == 1, { tab = 1; setMenuCollapsed(false) }, enabled = focusedControl == null,
                                                    text = { Text(stringResource(R.string.reader_settings)) },
                                                    selectedContentColor = menuForeground, unselectedContentColor = menuForeground.copy(alpha = .65f))
                                            }
                                        }
                                        IconButton({ searchOpen = true }, enabled = focusedControl == null && loaded,
                                            colors = IconButtonDefaults.iconButtonColors(containerColor = menuForeground.copy(alpha = .09f))) {
                                            Icon(Icons.Default.Search, stringResource(R.string.reader_search))
                                        }
                                    }
                                    HorizontalDivider(Modifier.fillMaxWidth(), color = menuForeground.copy(alpha = .3f))
                                }
                                AnimatedVisibility(visible = !collapsed,
                                    enter = expandVertically(tween(240), expandFrom = Alignment.Top) + fadeIn(tween(180)),
                                    exit = shrinkVertically(tween(220), shrinkTowards = Alignment.Top) + fadeOut(tween(160))) {
                                    if(tab==0) Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
                                        verticalArrangement=Arrangement.spacedBy(16.dp)) {
                                        Text(work.title,style=MaterialTheme.typography.titleLarge)
                                        work.author?.takeIf {it.isNotBlank()}?.let {Text(it,style=MaterialTheme.typography.bodyMedium)}
                                        LinearProgressIndicator(progress = { progressFraction },
                                            modifier = Modifier.fillMaxWidth(), color = menuForeground,
                                            trackColor = menuForeground.copy(alpha = .2f))
                                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                            if (indexed) {
                                                if (cursor.table?.layout?.metrics?.spread == true && lastPage % 2 == 0)
                                                    Text(stringResource(R.string.reader_spread_number, lastPage - 1, lastPage, pageCount))
                                                else Text(stringResource(R.string.reader_page_progress, lastPage, pageCount))
                                            }
                                            Text(percentage)
                                        }
                                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                                            val sections = listOf("toc" to R.string.reader_toc,"notes" to R.string.reader_notes,
                                                "images" to R.string.reader_illustrations)
                                            for((key,label) in sections) {
                                                OutlinedCard(onClick={collection=key},enabled=loaded,modifier=Modifier.weight(1f)) {
                                                    Box(Modifier.fillMaxWidth().heightIn(min=76.dp).padding(10.dp),contentAlignment=Alignment.Center) {
                                                        Text(stringResource(label),color=menuForeground,style=MaterialTheme.typography.labelLarge)
                                                    }
                                                }
                                            }
                                        }
                                    } else ReaderSettingsMenu(
                                        value=appearance,
                                        fontFamily = remember(faces) { faces?.first?.let { FontFamily(it) } },
                                        fonts=listOf("Roboto","Droid Serif","Open Sans","Tinos").map {it to it}+
                                            customFonts.map {it.name to it.name.substringAfter('_').substringBeforeLast('.')},
                                        fixedPages = book?.fixedPages ?: fixedDocument,
                                        focusedControl=focusedControl,
                                        onFocusControl={focusedControl=it},
                                        modifier=Modifier.fillMaxSize(),
                                        onImportFont={fontPicker.launch(arrayOf("*/*"))},
                                        onChange = ::applyAppearance
                                    )
                                }
                            }
                        }
                    }
                    if(menuVisible && focusedControl == null) {
                        IconButton(onClick={ closeReader() },modifier=Modifier.align(Alignment.TopStart).statusBarsPadding().padding(12.dp)
                            .background(menuBackground,CircleShape)) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack,stringResource(R.string.back),tint=menuForeground)
                        }
                    }
                    if (menuVisible && focusedControl == null && loaded) {
                        IconButton(onClick={
                            editing = bookmark ?: ReaderNote(UUID.randomUUID().toString(),"","",cursor.position.location,
                                kind="bookmark",start=cursor.offset)
                        },modifier=Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(12.dp).background(menuBackground,CircleShape)) {
                            Icon(if (bookmark==null) Icons.Default.BookmarkBorder else Icons.Default.Bookmark,
                                stringResource(R.string.reader_bookmark),tint=bookmark?.tint ?: menuForeground)
                        }
                    }
                    if (!menu && !searchOpen && footnote == null && collection == null &&
                        gallery == null && editing == null && selected == null) {
                        if (loaded && publication?.fixedPages == false) {
                            val count = stringResource(R.string.reader_page_progress, lastPage, pageCount)
                            val label = when {
                                !extra.counter -> ""
                                !indexed -> percentage
                                extra.counterFormat == "pages" -> count
                                extra.counterFormat == "both" -> "$count ($percentage)"
                                else -> percentage
                            }
                            Box(Modifier.align(Alignment.BottomCenter).displayCutoutPadding()
                                .fillMaxWidth(if (cursor.canReturn) .40f else .62f)
                                .height(28.dp).clickable(
                                    indication = null, interactionSource = remember { MutableInteractionSource() },
                                    onClickLabel = stringResource(R.string.reader_counter)
                                ) { applyAppearance(appearance.copy(extra = extra.cycleCounter())) },
                                contentAlignment = Alignment.Center) {
                                Text(label, color = foreground.copy(alpha = .65f), fontSize = 12.sp,
                                    maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                            }
                        }
                        cursor.returnPage?.let { destination ->
                            Text(if (indexed) stringResource(R.string.reader_return, destination + 1) else stringResource(R.string.back),
                                modifier = Modifier.align(Alignment.BottomEnd).displayCutoutPadding()
                                    .fillMaxWidth(.30f).padding(end = 16.dp).clickable { cursor.returnToText() }
                                    .padding(horizontal = 8.dp, vertical = 4.dp),
                                maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                textAlign = androidx.compose.ui.text.style.TextAlign.End,
                                style = MaterialTheme.typography.labelMedium, color = foreground,
                                textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline)
                        }
                    }
                    if (searchOpen) {
                        Surface(Modifier.fillMaxSize(), color = menuBackground, contentColor = menuForeground) {
                            ReaderSearchScreen(cursor.table, if (indexed) pageCount else 0,
                                onBack = { searchOpen = false },
                                onPage = { cursor.table?.pages?.getOrNull(it-1)?.let { page -> cursor.visit(page.start) }; searchOpen = false; menu = false },
                                onHit = { cursor.visit(it.start,it.start until it.end); searchOpen = false; menu = false })
                        }
                    }
                    collection?.let { section ->
                        Surface(Modifier.fillMaxSize(),color=menuBackground,contentColor=menuForeground) {
                            ReaderCollectionScreen(
                                section,book,file,notes,cursor.offset,::openImage,index,visibleImages,
                                notePage={ note -> cursor.table?.takeIf { it.complete }?.let { it.pageAt(it.restore(note.location,null)) + 1 } },
                                onReveal={revealed=revealed+it},
                                onBack={collection=null},
                                onJump={cursor.link(it);collection=null;menu=false},
                                onNoteJump={cursor.table?.restore(it.location,null)?.let { offset -> cursor.visit(offset) };collection=null;menu=false},
                                onAddNote={editing=ReaderNote(UUID.randomUUID().toString(),"","",cursor.position.location,start=cursor.offset)},
                                onEditNote={editing=it},
                                onDeleteNote={note->saveNotes(notes.filterNot {it.id==note.id})}
                            )
                        }
                    }
                    gallery?.let { id ->
                        if (publication != null) ReaderGallery(file,publication,id,visibleImages,index,
                            onReveal={revealed=revealed+it},onClose={gallery=null},
                            onJump={cursor.link(it);gallery=null;collection=null;menu=false})
                    }
                }
            }
        }
    }

    MaterialTheme(colorScheme=menuScheme) {
    selected?.let { quote ->
        fun dismissSelection() {
            selected = null
            cursor.highlight = null
        }
        fun draft(): ReaderNote {
            val range = cursor.highlight
            val location = range?.first?.let { cursor.table?.location(it) } ?: cursor.position.location
            return ReaderNote(UUID.randomUUID().toString(),quote,"",location,kind="highlight",
                start=range?.first ?: -1,end=range?.let { it.last+1 } ?: -1)
        }
        fun comment() {
            editing = draft()
            dismissSelection()
        }
        ModalBottomSheet(onDismissRequest = ::dismissSelection, containerColor = menuBackground, contentColor = menuForeground) {
            Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp)) {
                Text(quote, maxLines = 4, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                TextButton(onClick = ::comment) { Text(stringResource(R.string.reader_mark)) }
                TextButton(onClick = {
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                    clipboard.setPrimaryClip(android.content.ClipData.newPlainText(null, quote))
                    dismissSelection()
                }) { Text(stringResource(android.R.string.copy)) }
                TextButton(onClick = { shareReaderText(context, quote) }) { Text(stringResource(R.string.reader_share)) }
            }
        }
    }
    editing?.let { note ->
        MarkEditor(note,onClose={editing=null},onSave={ updated ->
            saveNotes(notes.filterNot { it.id==updated.id }+updated)
            editing=null
        },onDelete=if (notes.any { it.id==note.id }) ({
            saveNotes(notes.filterNot { it.id==note.id })
            editing=null
        }) else null)
    }
    if(footnote != null) ModalBottomSheet(onDismissRequest={footnote=null},containerColor=menuBackground,contentColor=menuForeground) {
        Column(Modifier.fillMaxWidth().heightIn(max=450.dp).verticalScroll(rememberScrollState()).navigationBarsPadding().padding(20.dp)) {
            Text(stringResource(R.string.reader_footnote),style=MaterialTheme.typography.titleMedium)
            Text(footnote.orEmpty(),style=MaterialTheme.typography.bodyLarge)
        }
    }
    }
}
