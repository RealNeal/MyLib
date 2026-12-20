package com.rn.library.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.graphicsLayer
import com.rn.library.R
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.FormatAlignLeft
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

data class ReaderAppearance(
    val theme: String, val font: String, val size: Float, val spacing: Float,
    val margin: Float, val brightness: Float, val orientation: String,
    val mode: String, val volumeKeys: String, val hyphenation: Boolean,
    val rtl: Boolean, val fitWidth: Boolean, val extra: ReaderExtras
)

private val standardKeys by lazy { keyRocker(false) }
private val invertedKeys by lazy { keyRocker(true) }

private fun keyRocker(inverted: Boolean): ImageVector =
    ImageVector.Builder("PageKeys", 24.dp, 24.dp, 24f, 24f).apply {
        path(stroke = SolidColor(Color.Black), strokeLineWidth = 1.4f, strokeLineCap = StrokeCap.Round) {
            moveTo(7f, 6f)
            curveTo(7f, -0.5f, 17f, -0.5f, 17f, 6f)
            lineTo(17f, 18f)
            curveTo(17f, 24.5f, 7f, 24.5f, 7f, 18f)
            close()
            moveTo(10f, 7f)
            lineTo(14f, 7f)
            moveTo(10f, 17f)
            lineTo(14f, 17f)
            val plus = if (inverted) 17f else 7f
            moveTo(12f, plus - 2f)
            lineTo(12f, plus + 2f)
        }
    }.build()

internal val readerOrientations = listOf(
    "auto" to R.string.reader_auto_rotate,
    "portrait" to R.string.reader_portrait,
    "landscape" to R.string.reader_landscape
)
internal val readerTransitions = listOf(
    "reveal" to R.string.reader_transition_reveal,
    "overlay" to R.string.reader_transition_overlay,
    "slide" to R.string.reader_transition_slide,
    "scroll" to R.string.reader_scroll,
    "none" to R.string.reader_transition_none,
    "flip" to R.string.reader_transition_flip,
    "fade" to R.string.reader_transition_fade
)
private val readerKeyModes = listOf(
    "off" to R.string.reader_off,
    "normal" to R.string.reader_keys_normal,
    "inverted" to R.string.reader_keys_inverted
)
private fun keyIcon(key: String) = when (key) {
    "normal" -> standardKeys
    "inverted" -> invertedKeys
    else -> Icons.AutoMirrored.Filled.VolumeOff
}

enum class ReaderAdjustment { SIZE, MARGINS, LINES, BRIGHTNESS }
internal val LocalReaderAccent = staticCompositionLocalOf { Color(0xff3d43b8) }
internal val LocalReaderColumn = staticCompositionLocalOf { Color(0xff3d43b8) }

internal val ReaderAppearance.keyMode get() = if (extra.keysEnabled) volumeKeys else "off"

internal fun ReaderAppearance.withKeyMode(key: String) = copy(
    volumeKeys = if (key == "off") volumeKeys else key,
    extra = extra.copy(keysEnabled = key != "off")
)

internal fun ReaderAppearance.volumeForward(volumeDown: Boolean) = volumeDown == (volumeKeys == "inverted")

@Composable
fun ReaderSettingsMenu(
    value: ReaderAppearance,
    fonts: List<Pair<String, String>>,
    fontFamily: FontFamily?,
    fixedPages: Boolean,
    focusedControl: ReaderAdjustment?,
    onFocusControl: (ReaderAdjustment?) -> Unit,
    onChange: (ReaderAppearance) -> Unit,
    onImportFont: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (fixedPages) {
        MangaSettingsPanel(value, onChange, modifier)
        return
    }
    val ink = LocalContentColor.current
    val normal = focusedControl == null
    var addFont by remember(value.font, fonts.size) { mutableStateOf(false) }
    var more by remember { mutableStateOf(false) }
    val scroll = rememberScrollState()
    var detail by remember { mutableStateOf<String?>(null) }
    BackHandler(detail != null && normal) { detail = null }
    // Do not place hidden controls: transparent click targets must not consume
    // taps intended to dismiss the isolated adjustment.
    val hidden = if (normal) Modifier else Modifier.clearAndSetSemantics { }.layout { measurable, constraints ->
        measurable.measure(constraints.copy(minHeight = 0))
        layout(constraints.minWidth, constraints.minHeight) {}
    }
    Box(modifier.clickable(enabled = !normal, indication = null,
        interactionSource = remember { MutableInteractionSource() }) { onFocusControl(null) }) {
        Column(Modifier.fillMaxSize().verticalScroll(scroll, enabled = normal).padding(horizontal=16.dp,vertical=10.dp),
            verticalArrangement = if (normal) Arrangement.spacedBy(8.dp) else Arrangement.Center) {
            ReaderThemeChoices(value, onChange, hidden)
            HorizontalDivider(Modifier.then(hidden), color = ink.copy(alpha = .2f))
            if (!fixedPages) {
                Row(Modifier.fillMaxWidth().then(hidden), verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.reader_font), Modifier.weight(.26f), color = ink.copy(alpha = .65f))
                    Column(Modifier.weight(.74f), horizontalAlignment = Alignment.End) {
                        Column(Modifier.fillMaxWidth().clickable(enabled = normal, indication = null,
                            interactionSource = remember { MutableInteractionSource() }) {
                            if (fonts.isNotEmpty()) {
                                val next = if (addFont) 0 else fonts.indexOfFirst { it.first == value.font } + 1
                                addFont = next >= fonts.size
                                if (!addFont) onChange(value.copy(font = fonts[next].first))
                            }
                        }.padding(vertical = 8.dp), horizontalAlignment = Alignment.End) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (addFont) {
                                    IconButton(onClick = onImportFont, enabled = normal) {
                                        Icon(Icons.Default.Add, stringResource(R.string.reader_import_font), Modifier.size(32.dp))
                                    }
                                }
                                Text(if (addFont) stringResource(R.string.reader_import_font)
                                    else fonts.firstOrNull { it.first == value.font }?.second ?: value.font,
                                    fontFamily = if (addFont) null else fontFamily,
                                    fontSize = if (addFont) 18.sp else 24.sp, textAlign = TextAlign.End)
                            }
                        }
                        Row(Modifier.horizontalScroll(rememberScrollState(), enabled = normal)) {
                            (fonts + ("" to stringResource(R.string.reader_import_font))).forEach { (key, label) ->
                                val selected = if (key.isEmpty()) addFont else !addFont && value.font == key
                                Box(Modifier.size(22.dp).semantics { contentDescription = label; this.selected = selected }
                                    .clickable(enabled = normal, indication = null,
                                        interactionSource = remember { MutableInteractionSource() }) {
                                        addFont = key.isEmpty()
                                        if (key.isNotEmpty()) onChange(value.copy(font = key))
                                    }, contentAlignment = Alignment.Center) {
                                    if (key.isEmpty()) Icon(Icons.Default.Add, null, Modifier.size(18.dp),
                                        tint = ink.copy(alpha = if (selected) 1f else .7f))
                                    else Box(Modifier.size(if (selected) 7.dp else 5.dp)
                                        .background(ink.copy(alpha = if (selected) 1f else .35f), CircleShape))
                                }
                            }
                        }
                    }
                }
                HorizontalDivider(Modifier.then(hidden), color = ink.copy(alpha = .2f))
            }
            BoxWithConstraints(Modifier.fillMaxWidth()) {
                val controlWidth = (maxWidth + 12.dp) / (if (fixedPages) 2 else 4) - 12.dp
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    @Composable
                    fun Control(kind: ReaderAdjustment, label: Int, number: Float, range: ClosedFloatingPointRange<Float>,
                        display: String, icon: ImageVector, change: (Float) -> Unit) {
                        val visible = normal || focusedControl == kind
                        ReaderVerticalControl(stringResource(label), number, range, display, icon,
                            Modifier.weight(1f).then(if (visible) Modifier else Modifier.alpha(0f).clearAndSetSemantics { }),
                            enabled = visible, focused = focusedControl == kind,
                            onFocus = { onFocusControl(kind) }, onChange = change)
                    }
                    if (!fixedPages) Control(ReaderAdjustment.SIZE, R.string.reader_font_size, value.size, 12f..36f,
                        value.size.roundToInt().toString(), Icons.Default.TextFields) { onChange(value.copy(size = it.roundToInt().toFloat())) }
                    Control(ReaderAdjustment.MARGINS, R.string.reader_margins, value.margin, 0f..48f,
                        value.margin.roundToInt().toString(), Icons.Default.Description) { onChange(value.copy(margin = it.roundToInt().toFloat())) }
                    if (!fixedPages) Control(ReaderAdjustment.LINES, R.string.reader_line_spacing, value.spacing, 1f..2.2f,
                        String.format(java.util.Locale.getDefault(), "%.2f", value.spacing), Icons.Default.FormatLineSpacing) { onChange(value.copy(spacing = it)) }
                    Control(ReaderAdjustment.BRIGHTNESS, R.string.reader_brightness, value.brightness.coerceAtLeast(0f), 0f..100f,
                        if (value.brightness < 0) stringResource(R.string.reader_auto) else "${value.brightness.roundToInt()}%",
                        Icons.Default.BrightnessHigh) { onChange(value.copy(brightness = it.roundToInt().toFloat())) }
                }
                if (focusedControl == ReaderAdjustment.BRIGHTNESS) {
                    FilledTonalButton(onClick = { onChange(value.copy(brightness = -1f)) },
                        modifier = Modifier.align(Alignment.BottomEnd).padding(end = controlWidth / 2 + 54.dp, bottom = 28.dp).size(60.dp),
                        shape = CircleShape, contentPadding = PaddingValues(0.dp),
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = if (value.brightness < 0) LocalReaderAccent.current else MaterialTheme.colorScheme.surface,
                            contentColor = if (value.brightness < 0) LocalReaderAccent.current.contrastingInk() else ink)) { Text(stringResource(R.string.reader_auto)) }
                }
            }
            HorizontalDivider(Modifier.then(hidden), color = ink.copy(alpha = .2f))
            TextButton(onClick = { more = !more }, enabled = normal, modifier = Modifier.fillMaxWidth().then(hidden)) {
                Icon(if (more) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null)
                Spacer(Modifier.width(10.dp))
                Text(stringResource(if (more) R.string.reader_less_settings else R.string.reader_more_settings))
            }
            androidx.compose.animation.AnimatedVisibility(more, modifier = Modifier.then(hidden),
                enter = androidx.compose.animation.expandVertically(expandFrom = Alignment.Top),
                exit = androidx.compose.animation.shrinkVertically(shrinkTowards = Alignment.Top)) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ReaderRoundChoice(stringResource(R.string.reader_orientation), null, true, normal,
                            Modifier.weight(1f), value.orientation) { detail = "orientation" }
                        ReaderRoundChoice(stringResource(R.string.reader_page_transition), null, true, normal,
                            Modifier.weight(1f), value.mode) { detail = "mode" }
                        ReaderRoundChoice(stringResource(R.string.reader_volume_keys), keyIcon(value.keyMode), value.extra.keysEnabled, normal,
                            Modifier.weight(1f)) { detail = "volume" }
                        ReaderRoundChoice(stringResource(R.string.reader_hyphenation), null, value.hyphenation, normal,
                            Modifier.weight(1f), "hyphen") { onChange(value.copy(hyphenation = !value.hyphenation)) }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ReaderRoundChoice(stringResource(R.string.reader_format),if (value.extra.justify) Icons.Default.FormatAlignJustify else Icons.AutoMirrored.Filled.FormatAlignLeft,value.extra.justify,normal && !fixedPages,
                            Modifier.weight(1f)) { detail = "format" }
                        ReaderRoundChoice(stringResource(R.string.reader_navigation), Icons.Default.TouchApp, false, normal,
                            Modifier.weight(1f)) { detail = "navigation" }
                        ReaderRoundChoice(stringResource(R.string.reader_spread), Icons.AutoMirrored.Filled.MenuBook, value.extra.spread, normal,
                            Modifier.weight(1f)) {
                            val spread = !value.extra.spread
                            onChange(value.copy(extra = value.extra.copy(spread = spread),
                                mode = if (spread && value.mode == "scroll") "none" else value.mode))
                        }
                    }
                }
            }
        }
        if (normal) detail?.let { section ->
            val title = when (section) {
                "format" -> R.string.reader_format
                "navigation" -> R.string.reader_navigation
                "orientation" -> R.string.reader_orientation
                "mode" -> R.string.reader_page_transition
                else -> R.string.reader_volume_keys
            }
            val choices = when (section) {
                "orientation" -> readerOrientations
                "mode" -> readerTransitions
                else -> readerKeyModes
            }
            val reveal = remember(section) { Animatable(0f) }
            LaunchedEffect(section) { reveal.animateTo(1f, tween(210)) }
            val selected = when (section) { "orientation" -> value.orientation; "mode" -> value.mode; else -> value.keyMode }
            Box(Modifier.matchParentSize().background(Color.Black.copy(alpha = .24f))
                .clickable(indication = null, interactionSource = remember { MutableInteractionSource() }) { detail = null })
            Surface(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(8.dp).graphicsLayer {
                alpha = reveal.value
                translationY = (1f - reveal.value) * 32.dp.toPx()
            }, shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.surface, border = androidx.compose.foundation.BorderStroke(1.dp, ink.copy(alpha = .25f))) {
                Column {
                    Row(Modifier.fillMaxWidth().padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(stringResource(title), Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.titleMedium)
                        IconButton({ detail = null }) { Icon(Icons.Default.Close, stringResource(R.string.reader_close_menu)) }
                    }
                    HorizontalDivider()
                    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (section in listOf("format","navigation")) ExtraPanel(section,value,fonts,onChange)
                        else choices.chunked(3).forEach { row ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                row.forEach { (key, label) ->
                                    ReaderRoundChoice(stringResource(label), if (section == "volume") keyIcon(key) else null,
                                        key == selected, true, Modifier.weight(1f), key) {
                                        onChange(when (section) {
                                            "orientation" -> value.copy(orientation = key)
                                            "mode" -> value.copy(mode = key)
                                            else -> value.withKeyMode(key)
                                        })
                                    }
                                }
                            }
                        }
                        if (section == "mode") FilledTonalButton(onClick = { onChange(value.copy(rtl = !value.rtl)) },
                            modifier = Modifier.fillMaxWidth()) {
                            if (value.rtl) Icon(Icons.Default.Check, null, Modifier.padding(end = 8.dp))
                            Text(stringResource(R.string.reader_left_hand))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ReaderRoundChoice(label: String, icon: ImageVector?, selected: Boolean, enabled: Boolean,
    modifier: Modifier = Modifier, symbol: String = "", onClick: () -> Unit) {
    val ink = LocalContentColor.current
    val accent = LocalReaderAccent.current
    val fill by animateColorAsState(if (selected) accent else ink.copy(alpha = .12f), tween(180), label = "choiceFill")
    val tint by animateColorAsState(if (selected) accent.contrastingInk() else ink.copy(alpha = .7f), tween(180), label = "choiceInk")
    Column(modifier.alpha(if (enabled) 1f else .4f), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.size(64.dp).clip(CircleShape).background(fill)
            .semantics { contentDescription = label; this.selected = selected }
            .clickable(enabled = enabled, indication = null, interactionSource = remember { MutableInteractionSource() }, onClick = onClick), contentAlignment = Alignment.Center) {
            if (icon == null) ReaderChoiceIcon(symbol, selected, tint)
            else Icon(icon, null, Modifier.size(if (icon === standardKeys || icon === invertedKeys) 38.dp else 30.dp), tint = tint)
        }
        Text(label, fontSize = 12.sp, textAlign = TextAlign.Center, color = ink.copy(alpha = .7f))
    }
}

@Composable
private fun ReaderVerticalControl(label: String, value: Float, range: ClosedFloatingPointRange<Float>,
    display: String, icon: ImageVector, modifier: Modifier, enabled: Boolean, focused: Boolean,
    onFocus: () -> Unit, onChange: (Float) -> Unit) {
    val ink = LocalContentColor.current
    val change by rememberUpdatedState(onChange)
    val focus by rememberUpdatedState(onFocus)
    val isFocused by rememberUpdatedState(focused)
    val fraction = ((value - range.start) / (range.endInclusive - range.start)).coerceIn(0f, 1f)
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.widthIn(max = if (focused) 80.dp else 64.dp).fillMaxWidth().height(if (focused) 200.dp else 144.dp).clip(RoundedCornerShape(48.dp))
            .background(if (focused) Color(0xff30335b).copy(alpha = .48f) else ink.copy(alpha = .06f))
            .border(1.dp, ink.copy(alpha = .25f), RoundedCornerShape(48.dp))
            .semantics {
                contentDescription = label
                progressBarRangeInfo = ProgressBarRangeInfo(value.coerceIn(range), range)
                if (enabled) {
                    setProgress { change(it.coerceIn(range)); true }
                    onLongClick { focus(); true }
                } else disabled()
            }
            .pointerInput(range, enabled) {
                if (!enabled) return@pointerInput
                coroutineScope {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        down.consume()
                        val alreadyFocused = isFocused
                        var adjusting = alreadyFocused
                        val hold = launch {
                            delay(viewConfiguration.longPressTimeoutMillis)
                            adjusting = true
                            focus()
                        }
                        try {
                            while (true) {
                                val event = awaitPointerEvent()
                                val point = event.changes.firstOrNull { it.id == down.id } ?: break
                                if (!adjusting && (point.position - down.position).getDistance() > viewConfiguration.touchSlop) {
                                    adjusting = true
                                    hold.cancel()
                                    focus()
                                }
                                // Long press itself only reveals the control; moving adjusts the value.
                                if ((adjusting && point.position != point.previousPosition) || (!point.pressed && (!adjusting || alreadyFocused) && point.position == down.position)) {
                                    change(range.start + (1f - point.position.y / size.height).coerceIn(0f, 1f) * (range.endInclusive - range.start))
                                }
                                point.consume()
                                if (!point.pressed) break
                            }
                        } finally { hold.cancel() }
                    }
                }
            }, contentAlignment = Alignment.BottomCenter) {
            Box(Modifier.fillMaxWidth().fillMaxHeight(fraction).background(LocalReaderColumn.current.copy(alpha = if (focused) .55f else .8f)))
            Text(display, Modifier.align(Alignment.Center), color = if (focused) Color.White else ink,
                style = MaterialTheme.typography.titleMedium)
            Icon(icon, null, Modifier.padding(bottom = 14.dp).size(28.dp), tint = if (focused) Color.White else ink)
        }
        Text(label, fontSize = 12.sp, maxLines = 2, color = if (focused) Color.Transparent else ink.copy(alpha = .65f))
    }
}
