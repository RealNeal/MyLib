package com.rn.library.ui.screens

import android.os.Build
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.material.icons.filled.Close
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.rn.library.R
import com.rn.library.ui.AppSettings
import com.rn.library.ui.components.ColorPickerDialog
import com.rn.library.ui.components.ColorSettingItemRow
import kotlin.math.roundToInt
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

@Composable
internal fun readerPalette(theme: String, extra: ReaderExtras): Pair<Color, Color> {
    val dark = isSystemInDarkTheme()
    val context = LocalContext.current
    return when (theme) {
        "system" -> extra.palette(if (dark) "dark" else "light")
        "material" -> {
            val scheme = if (Build.VERSION.SDK_INT >= 31) {
                if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            } else if (dark) darkColorScheme() else lightColorScheme()
            scheme.background to scheme.onBackground
        }
        else -> extra.palette(theme)
    }
}

internal fun Color.contrastingInk() = if (luminance() > .179f) Color.Black else Color.White

@Composable
internal fun readerMenuStyle(theme: String, extra: ReaderExtras): ReaderCustomStyle {
    val custom = theme == "custom"
    val style = if (custom) extra.style else ReaderCustomStyle()
    val context = LocalContext.current
    val appDynamic = AppSettings.isDynamicColorsEnabled(context)
    if (custom && (!style.materialYou || Build.VERSION.SDK_INT < 31) || !custom && !appDynamic) return style
    // Match the original reader palette. A custom menu can opt in independently of the app.
    val colors = if (custom && !appDynamic && Build.VERSION.SDK_INT >= 31) {
        if (isSystemInDarkTheme()) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    } else MaterialTheme.colorScheme
    val background = colors.secondaryContainer
    val ink = if (background.luminance() > .5f) Color.Black else Color.White
    return ReaderCustomStyle(menu = background.toArgb(), menuInk = ink.toArgb())
}

@Composable
internal fun ReaderThemeChoices(value: ReaderAppearance, onChange: (ReaderAppearance) -> Unit,
    modifier: Modifier = Modifier) {
    var editing by rememberSaveable { mutableStateOf(false) }
    val ink = LocalContentColor.current
    val spectrum = remember {
        Brush.sweepGradient(listOf(Color.Red, Color.Yellow, Color.Green, Color.Cyan, Color.Blue, Color.Magenta, Color.Red))
    }
    Row(Modifier.fillMaxWidth().then(modifier), horizontalArrangement = Arrangement.SpaceAround) {
        for ((key, title) in listOf("light" to R.string.reader_theme_light, "sepia" to R.string.reader_sepia,
            "dim" to R.string.reader_theme_dim, "dark" to R.string.reader_theme_dark, "custom" to R.string.reader_custom_theme)) {
            val label = stringResource(title)
            val chosen = value.theme == key
            val color = value.extra.palette(key).first
            Box(Modifier.weight(1f).padding(horizontal = 3.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.widthIn(max = 52.dp).fillMaxWidth().aspectRatio(1f)
                    .semantics { contentDescription = label; selected = chosen }
                    .clip(CircleShape).clickable(indication = null, interactionSource = remember { MutableInteractionSource() }) {
                        if (key == "custom") editing = true else onChange(value.copy(theme = key))
                    }.then(if (key == "custom") Modifier.background(spectrum) else Modifier.background(color))
                    .border(if (chosen) 3.dp else 1.dp,
                        if (chosen) LocalReaderAccent.current else ink.copy(alpha = .35f), CircleShape),
                    contentAlignment = Alignment.Center) {
                    if (key == "custom") {
                        Box(Modifier.fillMaxSize(.6f).background(Color(0xff122132), CircleShape))
                    } else if (chosen) Icon(Icons.Default.Check, null, Modifier.size(28.dp), tint = color.contrastingInk())
                }
            }
        }
    }
    if (editing) ReaderThemeDialog(value.extra, { editing = false }) {
        onChange(value.copy(theme = "custom", extra = it))
        editing = false
    }
}

private fun readable(a: Color, b: Color): Boolean {
    val first = a.luminance()
    val second = b.luminance()
    return (maxOf(first, second) + .05f) / (minOf(first, second) + .05f) >= 4.5f
}

@Composable
private fun ReaderThemeDialog(extra: ReaderExtras, dismiss: () -> Unit, save: (ReaderExtras) -> Unit) {
    var style by rememberSaveable { mutableStateOf(extra.style) }
    var paper by rememberSaveable { mutableIntStateOf(hexColor(extra.custom.first).toArgb()) }
    var ink by rememberSaveable { mutableIntStateOf(hexColor(extra.custom.second).toArgb()) }
    var picker by rememberSaveable { mutableIntStateOf(0) }
    val (page, text) = style.page(Color(paper), Color(ink))
    val dynamicEnabled = Build.VERSION.SDK_INT >= 31 && style.materialYou
    val pageValid = readable(page, text)
    val menuValid = dynamicEnabled || readable(Color(style.menu), Color(style.menuInk))
    val colors = MaterialTheme.colorScheme
    val rowColor = colors.onSurface.copy(alpha = .07f)
    @Composable fun field(label: Int, argb: Int, update: (Int) -> Unit) {
        val title = stringResource(label)
        ColorSettingItemRow(title, argb, true, rowColor, colors.onSurface) { picker = label }
        if (picker == label) ColorPickerDialog(title, argb, { picker = 0 }, update)
    }
    @Composable fun dim(label: Int, amount: Float, change: (Float) -> Unit) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(label), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Text("${(amount * 100).roundToInt()}%")
        }
        Slider(amount, change)
    }
    Dialog(dismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.padding(vertical = 20.dp).widthIn(max = 420.dp).fillMaxWidth(.92f),
            shape = RoundedCornerShape(24.dp), color = colors.surface, contentColor = colors.onSurface) {
            Column(Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.reader_custom_theme), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                    IconButton(dismiss) { Icon(Icons.Default.Close, stringResource(R.string.cancel)) }
                }
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    field(R.string.reader_paper, paper) { paper = it }
                    dim(R.string.reader_paper_dim, style.paperDim) { style = style.copy(paperDim = it) }
                    field(R.string.reader_ink, ink) { ink = it }
                    dim(R.string.reader_ink_dim, style.inkDim) { style = style.copy(inkDim = it) }
                    Surface(color = page, contentColor = text, shape = MaterialTheme.shapes.medium) {
                        Text(stringResource(R.string.reader_sample), Modifier.fillMaxWidth().padding(16.dp))
                    }
                    if (!pageValid) Text(stringResource(R.string.reader_low_contrast))
                    HorizontalDivider()
                    Text(stringResource(R.string.reader_menu_colors), style = MaterialTheme.typography.titleMedium)
                    if (Build.VERSION.SDK_INT >= 31) Row(Modifier.fillMaxWidth().background(rowColor, RoundedCornerShape(12.dp))
                        .padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(R.string.dynamic_color_material_you), Modifier.weight(1f))
                        Switch(dynamicEnabled, { style = style.copy(materialYou = it) })
                    }
                    if (!dynamicEnabled) {
                        field(R.string.reader_menu_background, style.menu) { style = style.copy(menu = it) }
                        field(R.string.reader_menu_ink, style.menuInk) { style = style.copy(menuInk = it) }
                        if (!menuValid) Text(stringResource(R.string.reader_low_contrast))
                        field(R.string.reader_settings_accent, style.accent) { style = style.copy(accent = it) }
                        field(R.string.reader_settings_column, style.column) { style = style.copy(column = it) }
                    }
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton({
                        style = ReaderCustomStyle()
                        val defaults = ReaderExtras(night = extra.night).custom
                        paper = hexColor(defaults.first).toArgb()
                        ink = hexColor(defaults.second).toArgb()
                    }, Modifier.weight(1f)) { Text(stringResource(R.string.reset_to_default)) }
                    Button(onClick = {
                        fun hex(argb: Int) = "%06X".format(argb and 0xffffff)
                        save(if (extra.night) extra.copy(nightPaper = hex(paper), nightInk = hex(ink), style = style)
                            else extra.copy(dayPaper = hex(paper), dayInk = hex(ink), style = style))
                    }, enabled = pageValid && menuValid) { Text(stringResource(R.string.save)) }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MangaSettingsPanel(value: ReaderAppearance, onChange: (ReaderAppearance) -> Unit, modifier: Modifier = Modifier) {
    val extra = value.extra
    @Composable fun choices(title: String, options: List<Pair<String, String>>, selected: String, change: (String) -> Unit) {
        Text(title, style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEach { (key, label) ->
                val animated = readerTransitions.any { it.first == key } || readerOrientations.any { it.first == key }
                FilterChip(selected == key, { change(key) }, label = { Text(label) },
                    leadingIcon = if (!animated) null else ({
                        ReaderChoiceIcon(key, selected == key, LocalContentColor.current, Modifier.size(24.dp))
                    }))
            }
        }
    }
    @Composable fun toggle(label: String, checked: Boolean, change: (Boolean) -> Unit) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f))
            Switch(checked, change)
        }
    }
    Column(modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Настройки манги", style = MaterialTheme.typography.titleLarge)
        choices("Чтение", listOf("ltr" to "Слева направо", "rtl" to "Справа налево", "vertical" to "Вертикально", "webtoon" to "Вебтун"), extra.mangaMode) {
            onChange(value.copy(rtl = it == "rtl", extra = extra.copy(mangaMode = it)))
        }
        choices("Размер изображения", listOf("width" to "По ширине", "height" to "По высоте", "fit" to "Целиком", "fill" to "Заполнить", "original" to "Оригинал"), extra.imageScale) {
            onChange(value.copy(extra = extra.copy(imageScale = it)))
        }
        Text("Вебтун показывает страницы по ширине без промежутков. Двойное нажатие увеличивает или сбрасывает масштаб.", style = MaterialTheme.typography.bodySmall)
        if (extra.mangaMode != "webtoon") {
            Text("Промежуток между страницами: ${extra.pageGap.toInt()}")
            Slider(extra.pageGap, { onChange(value.copy(extra = extra.copy(pageGap = it))) }, valueRange = 0f..32f)
        }
        ReaderThemeChoices(value, onChange)
        choices(stringResource(R.string.reader_orientation), readerOrientations.map { it.first to stringResource(it.second) },
            value.orientation) { onChange(value.copy(orientation = it)) }
        toggle("Полноэкранный режим", extra.fullscreen) { onChange(value.copy(extra = extra.copy(fullscreen = it))) }
        toggle("Жесты и масштабирование", extra.gestures) { onChange(value.copy(extra = extra.copy(gestures = it))) }
        choices(stringResource(R.string.reader_volume_keys), listOf(
            "off" to stringResource(R.string.reader_off), "normal" to stringResource(R.string.reader_keys_normal),
            "inverted" to stringResource(R.string.reader_keys_inverted)), value.keyMode) {
            onChange(value.withKeyMode(it))
        }
        if (extra.mangaMode in listOf("ltr", "rtl")) {
            toggle("Две страницы в альбомной ориентации", extra.spread) { onChange(value.copy(extra = extra.copy(spread = it))) }
            choices(stringResource(R.string.reader_page_transition),
                readerTransitions.filterNot { it.first == "scroll" }.map { it.first to stringResource(it.second) }, value.mode) {
                onChange(value.copy(mode = it))
            }
            Text("Зона нажатия: ${(extra.edge * 100).toInt()} %")
            Slider(extra.edge, { onChange(value.copy(extra = extra.copy(edge = it))) }, valueRange = .15f.. .45f)
        }
    }
}
