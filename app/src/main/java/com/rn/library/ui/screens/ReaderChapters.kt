package com.rn.library.ui.screens

import android.content.SharedPreferences
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.findViewTreeLifecycleOwner
import com.rn.library.data.Work
import com.rn.library.data.WorkType
import com.rn.library.data.readProgressUnits
import org.json.JSONArray
import org.json.JSONObject

internal data class ChapterHeading(val start: Int, val title: String, val depth: Int = 0)

private val chapterLabel = Regex(
    """^(?:(?:глава|гл\.|chapter|chapitre|kapitel|cap[ií]tulo)(?:\s|\d|$)|第.{1,12}[章节回話]|제\s*\d+\s*장)""",
    RegexOption.IGNORE_CASE
)
private val nonChapter = Regex(
    """^(?:обложка|титульный лист|оглавление|содержание|аннотация|иллюстрации|примечания|сноски|об авторе|выходные данные|copyright|cover|title page|table of contents|contents|illustrations|footnotes|endnotes|about the author|colophon)(?:\s|$)""",
    RegexOption.IGNORE_CASE
)
private val partLabel = Regex("""^(?:(?:часть|том|книга|part|volume|book)\s+\S+|(?:пролог|эпилог|предисловие|послесловие|prologue|epilogue|preface|afterword)\b)""",RegexOption.IGNORE_CASE)

// A structural heading may share an anchor with its first child.
internal fun chapterRanges(headings: List<ChapterHeading>, length: Int): List<IntRange> {
    val entries = headings.filter { it.start in 0 until length }
        .map { it.copy(title=it.title.trim()) }.sortedBy { it.start }
    val named = entries.any { chapterLabel.containsMatchIn(it.title) }
    val boundaries = java.util.TreeSet<Int>()
    val starts = sortedSetOf<Int>()
    for ((i,entry) in entries.withIndex()) {
        val title = entry.title
        val group = (entries.getOrNull(i+1)?.depth ?: 0) > entry.depth
        when {
            nonChapter.containsMatchIn(title) -> boundaries.add(entry.start)
            chapterLabel.containsMatchIn(title) -> starts.add(entry.start)
            group || (named && partLabel.containsMatchIn(title)) -> boundaries.add(entry.start)
            !named && title.isNotEmpty() -> starts.add(entry.start)
        }
    }
    boundaries.addAll(starts)
    boundaries.add(length)
    return starts.map { it until boundaries.higher(it)!! }
}

private fun Work.readerUnit(): Int? = activeUnitIndex?.takeIf { it in unitProgress.indices }
    ?: unitProgress.indexOfLast { it.completed > 0.0 }.takeIf { it >= 0 }
    ?: unitProgress.indices.firstOrNull()

private fun Work.unitCount(): Double = readerUnit()?.let { unitProgress[it].completed } ?: readProgressUnits(this)

internal fun Work.withReadChapters(count: Int): Work {
    if (count <= 0 || (type != WorkType.BOOK && type != WorkType.MANGA)) return this
    val current = maxOf(readProgressUnits(this),progress ?: 0.0)
    val limit = (if (type == WorkType.BOOK) bookChapters else chapters)?.takeIf { it > 0 }
    val index = readerUnit()
    val unit = index?.let { unitProgress[it] }
    val available = unit?.total?.takeIf { it > 0 }?.minus(unit.completed) ?: Double.MAX_VALUE
    val added = minOf(count.toDouble(),available,(limit ?: Double.MAX_VALUE)-current)
    if (added <= 0) return this
    if (unit == null || index == null) return copy(progress=current+added)
    val units = unitProgress.toMutableList()
    units[index] = unit.copy(completed=unit.completed+added)
    val total = units.sumOf { it.completed }
    if (total <= (progress ?: 0.0)) return this
    return copy(unitProgress=units,progress=total)
}

// Store continuous coverage in text offsets so repagination cannot add chapters.
internal class ChapterProgress(
    private val work: Work, private val ranges: List<IntRange>, saved: String?,
    private val persist: (String) -> Unit = {}
) {
    private val completed = mutableSetOf<Int>()
    private val through = mutableMapOf<Int,Int>()
    private val initial: Int
    var dirty = false
        private set

    init {
        val old = saved?.let { runCatching { JSONObject(it) }.getOrNull() }
        val count = work.unitCount()
        if (old != null && old.optDouble("count") == count && old.optInt("size") == ranges.size) {
            old.optJSONArray("done")?.let { ids ->
                for (i in 0 until ids.length()) {
                    val id = ids.optInt(i,-1)
                    if (id in ranges.indices) completed.add(id)
                }
            }
            old.optJSONObject("through")?.let { partial ->
                partial.keys().forEach { key ->
                    val id = key.toIntOrNull() ?: return@forEach
                    val end = partial.optInt(key)
                    if (id in ranges.indices && end in ranges[id]) through[id] = end
                }
            }
        } else {
            // A manual edit supersedes an older automatic count.
            repeat(count.toInt().coerceIn(0,ranges.size)) { completed.add(it) }
        }
        initial = completed.size
    }

    fun read(from: Int, until: Int) {
        if (from >= until || ranges.isEmpty()) return
        val found = ranges.binarySearchBy(from) { it.first }
        var i = if (found >= 0) found else (-found-2).coerceAtLeast(0)
        while (i < ranges.size && ranges[i].first < until) {
            val range = ranges[i]
            val previous = through[i] ?: range.first
            // A jump to the middle does not fill the gap before it.
            if (i !in completed && from <= previous && until > previous) {
                if (until > range.last) {
                    through.remove(i)
                    completed.add(i)
                } else through[i] = until
                dirty = true
            }
            i++
        }
    }

    fun updatedWork(): Work = work.withReadChapters(completed.size-initial)

    fun snapshot(): String {
        val partial = JSONObject()
        through.forEach { (id,end) -> partial.put(id.toString(),end) }
        return JSONObject().put("size",ranges.size).put("count",updatedWork().unitCount())
            .put("done",JSONArray(completed.toList())).put("through",partial).toString()
    }

    fun save() {
        if (!dirty) return
        persist(snapshot())
        dirty=false
    }
}

@Composable
internal fun rememberChapterProgress(
    work: Work, identity: String, prefs: SharedPreferences, ranges: List<IntRange>,
    saveWork: (Work,Boolean) -> Boolean,
    snapshotWork: (Work) -> Work = { it }
): ChapterProgress {
    val key = identity + ":chapters:" + (work.readerUnit() ?: -1)
    val progress = remember(work,key,ranges) {
        ChapterProgress(work,ranges,prefs.getString(key,null)) { prefs.edit().putString(key,it).apply() }
    }
    val owner = LocalView.current.findViewTreeLifecycleOwner()
    val save by rememberUpdatedState(saveWork)
    val snapshot by rememberUpdatedState(snapshotWork)
    DisposableEffect(owner,progress) {
        val observer = LifecycleEventObserver { _,event ->
            if (event == Lifecycle.Event.ON_STOP) {
                val updated = snapshot(progress.updatedWork())
                if (!progress.dirty && updated == work) return@LifecycleEventObserver
                if (updated == work || save(updated,false)) progress.save()
            }
        }
        owner?.lifecycle?.addObserver(observer)
        onDispose {
            owner?.lifecycle?.removeObserver(observer)
        }
    }
    return progress
}
