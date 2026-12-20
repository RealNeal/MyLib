package com.rn.library.ui.screens

import android.content.SharedPreferences
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.rn.library.R
import kotlin.math.roundToInt

data class ReaderCustomStyle(
    val paperDim: Float = 0f, val inkDim: Float = 0f,
    val menu: Int = 0xff171936.toInt(), val menuInk: Int = 0xffffffff.toInt(),
    val accent: Int = 0xff3d43b8.toInt(), val column: Int = 0xff3d43b8.toInt(),
    val materialYou: Boolean = false
) : java.io.Serializable {
    fun page(paper: Color, ink: Color) =
        lerp(paper, Color.Black, paperDim) to lerp(ink, Color.Black, inkDim)
}

data class ReaderExtras(
    val night: Boolean = false, val dayTheme: String = "sepia", val nightTheme: String = "dark",
    val dayPaper: String = "F8E9CE", val dayInk: String = "373431",
    val nightPaper: String = "171820", val nightInk: String = "DADAE2",
    val dayDim: Float = 0f, val nightDim: Float = .12f,
    val dayBrightness: Float = -1f, val nightBrightness: Float = -1f,
    val indent: Float = 1.5f, val gap: Float = .3f,
    val chapterBreak: Boolean = true, val justify: Boolean = true,
    val edge: Float = .3f, val duration: Int = PAGE_TURN_MS, val counter: Boolean = true,
    val spoilers: Boolean = true,
    val weight: Int = 400, val letters: Float = 0f, val headingFont: String = "", val spread: Boolean = false,
    val keysEnabled: Boolean = true,
    val mangaMode: String = "ltr", val imageScale: String = "fit", val pageGap: Float = 0f,
    val fullscreen: Boolean = true, val gestures: Boolean = true,
    val style: ReaderCustomStyle = ReaderCustomStyle(),
    val counterFormat: String = "percent"
) {
    fun cycleCounter(): ReaderExtras = when {
        !counter -> copy(counter = true, counterFormat = "percent")
        counterFormat == "percent" -> copy(counterFormat = "pages")
        counterFormat == "pages" -> copy(counterFormat = "both")
        else -> copy(counter = false, counterFormat = "percent")
    }
    val dim get() = if (night) nightDim else dayDim
    val custom get() = if (night) nightPaper to nightInk else dayPaper to dayInk
    fun palette(theme: String): Pair<Color,Color> = when (theme) {
        "light" -> Color.White to Color.Black
        "dark" -> Color(0xff171616) to Color.White
        "amoled" -> Color.Black to Color(0xffeeeeee)
        "dim" -> Color(0xff30323c) to Color.White
        "custom" -> style.page(hexColor(custom.first), hexColor(custom.second))
        else -> Color(0xfff3e7cb) to Color(0xff373431)
    }
    fun save(prefs: SharedPreferences) {
        prefs.edit().putBoolean("night",night).putString("dayTheme",dayTheme).putString("nightTheme",nightTheme)
            .putString("dayPaper",dayPaper).putString("dayInk",dayInk).putString("nightPaper",nightPaper).putString("nightInk",nightInk)
            .putFloat("dayDim",dayDim).putFloat("nightDim",nightDim)
            .putFloat("dayBrightness",dayBrightness).putFloat("nightBrightness",nightBrightness)
            .putFloat("indent",indent).putFloat("gap",gap)
            .putBoolean("chapterBreak",chapterBreak).putBoolean("justify",justify)
            .putFloat("edge",edge).putInt("pageTurnMs",duration).putBoolean("counter",counter).putString("counterFormat",counterFormat).putBoolean("spoilers",spoilers)
            .putInt("weight",weight).putFloat("letters",letters).putString("headingFont",headingFont)
            .putBoolean("spread",spread).putBoolean("keysEnabled",keysEnabled)
            .putString("mangaMode",mangaMode).putString("imageScale",imageScale).putFloat("pageGap",pageGap)
            .putBoolean("fullscreen",fullscreen).putBoolean("gestures",gestures)
            .putFloat("customPaperDim", style.paperDim).putFloat("customInkDim", style.inkDim)
            .putInt("customMenu", style.menu).putInt("customMenuInk", style.menuInk)
            .putInt("customAccent", style.accent).putInt("customColumn", style.column)
            .putBoolean("customMaterialYou", style.materialYou).apply()
    }
    companion object {
        fun read(p: SharedPreferences): ReaderExtras {
            val d = ReaderExtras()
            val oldDim = p.getFloat(if (p.getBoolean("night", false)) "nightDim" else "dayDim", 0f)
            return ReaderExtras(p.getBoolean("night",false),p.getString("dayTheme",null) ?: d.dayTheme,
                p.getString("nightTheme",null) ?: d.nightTheme,p.getString("dayPaper",null) ?: d.dayPaper,
                p.getString("dayInk",null) ?: d.dayInk,p.getString("nightPaper",null) ?: d.nightPaper,
                p.getString("nightInk",null) ?: d.nightInk,p.getFloat("dayDim",d.dayDim),p.getFloat("nightDim",d.nightDim),
                p.getFloat("dayBrightness",-1f),p.getFloat("nightBrightness",-1f),
                p.getFloat("indent",d.indent),p.getFloat("gap",d.gap),
                p.getBoolean("chapterBreak",true),p.getBoolean("justify",true),p.getFloat("edge",d.edge),
                // Older releases wrote 240 even if only an unrelated setting was changed.
                p.getInt("pageTurnMs", p.getInt("duration", d.duration).takeUnless { it == 240 } ?: d.duration)
                    .coerceIn(100, 600),p.getBoolean("counter",true),p.getBoolean("spoilers",true),
                p.getInt("weight",400),p.getFloat("letters",0f),p.getString("headingFont",null).orEmpty(),p.getBoolean("spread",false),
                p.getBoolean("keysEnabled",true),
                p.getString("mangaMode", "ltr") ?: "ltr", p.getString("imageScale", "fit") ?: "fit",
                p.getFloat("pageGap", 0f).coerceIn(0f, 32f), p.getBoolean("fullscreen", true), p.getBoolean("gestures", true),
                ReaderCustomStyle(
                    p.getFloat("customPaperDim", oldDim).coerceIn(0f, 1f),
                    p.getFloat("customInkDim", oldDim).coerceIn(0f, 1f),
                    p.getInt("customMenu", d.style.menu), p.getInt("customMenuInk", d.style.menuInk),
                    p.getInt("customAccent", d.style.accent), p.getInt("customColumn", d.style.column),
                    p.getBoolean("customMaterialYou", false)
                ),
                p.getString("counterFormat", null) ?: "percent")
        }
    }
}

internal fun hexColor(hex: String) = Color(0xff000000.toInt() or (hex.toIntOrNull(16) ?: 0))

@Composable
internal fun ExtraPanel(detail: String,value: ReaderAppearance,fonts: List<Pair<String,String>>,onChange: (ReaderAppearance) -> Unit) {
    val extra = value.extra
    fun set(next: ReaderExtras) = onChange(value.copy(extra=next))
    @Composable
    fun toggle(label: Int,checked: Boolean,change: (Boolean) -> Unit) {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            Text(stringResource(label),Modifier.weight(1f))
            Switch(checked,change)
        }
    }
    @Composable
    fun slider(label: Int,v: Float,range: ClosedFloatingPointRange<Float>,scale: Int,change: (Float) -> Unit) {
        Column {
            Row {
                Text(stringResource(label),Modifier.weight(1f))
                Text((v*scale).roundToInt().toString())
            }
            Slider(v,change,valueRange=range)
        }
    }
    when (detail) {
        "format" -> {
            if (android.os.Build.VERSION.SDK_INT >= 26) {
                slider(R.string.reader_weight,extra.weight.toFloat(),100f..900f,1) {
                    set(extra.copy(weight=(it/100).roundToInt()*100))
                }
            } else toggle(R.string.reader_bold,extra.weight >= 600) { set(extra.copy(weight=if(it) 700 else 400)) }
            slider(R.string.reader_letters,extra.letters,-.05f.. .25f,100) {set(extra.copy(letters=it))}
            val options = listOf("" to stringResource(R.string.reader_same_font)) + fonts
            val i = options.indexOfFirst { it.first == extra.headingFont }.coerceAtLeast(0)
            OutlinedButton(onClick={set(extra.copy(headingFont=options[(i+1)%options.size].first))},modifier=Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.reader_heading_font,options[i].second))
            }
            slider(R.string.reader_indent,extra.indent,0f..3f,100) {set(extra.copy(indent=it))}
            slider(R.string.reader_gap,extra.gap,0f..1.5f,100) {set(extra.copy(gap=it))}
            if (android.os.Build.VERSION.SDK_INT >= 26)
                toggle(R.string.reader_justify,extra.justify) {set(extra.copy(justify=it))}
            toggle(R.string.reader_chapter_break,extra.chapterBreak) {set(extra.copy(chapterBreak=it))}
        }
        "navigation" -> {
            slider(R.string.reader_edge,extra.edge,.15f.. .45f,100) {set(extra.copy(edge=it))}
            slider(R.string.reader_duration,extra.duration.toFloat(),100f..600f,1) {set(extra.copy(duration=it.roundToInt()))}
            toggle(R.string.reader_counter,extra.counter) {set(extra.copy(counter=it))}
            toggle(R.string.reader_spoilers,extra.spoilers) {set(extra.copy(spoilers=it))}
        }
    }
}
