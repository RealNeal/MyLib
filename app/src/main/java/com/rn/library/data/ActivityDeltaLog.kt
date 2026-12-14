package com.rn.library.data

import android.content.Context
import java.io.File
import java.time.LocalDate

/**
 * Лог активности чтения/просмотра.
 * Хранит события в локальной базе данных SQLite (таблица activity_events).
 */
class ActivityDeltaLog(context: Context) {
    private val dbHelper = LibraryDatabaseHelper.getInstance(context)

    fun appendEvent(event: ActivityDeltaEvent) {
        dbHelper.appendActivityEvent(event)
    }

    fun deductEventProgress(
        workId: String,
        readDeduct: Double,
        watchDeduct: Double,
        fallbackDate: LocalDate
    ) {
        if (readDeduct <= 0.0 && watchDeduct <= 0.0) return
        val events = loadEvents().toMutableList()

        if (readDeduct > 0.0) {
            var remaining = readDeduct
            val matchingIndices = events.mapIndexedNotNull { index, event ->
                if (event.workId == workId && event.readDelta > 0.0) index else null
            }.sortedByDescending { events[it].date }

            for (idx in matchingIndices) {
                val event = events[idx]
                if (event.readDelta >= remaining) {
                    events[idx] = event.copy(readDelta = event.readDelta - remaining)
                    remaining = 0.0
                    break
                } else {
                    remaining -= event.readDelta
                    events[idx] = event.copy(readDelta = 0.0)
                }
            }

            if (remaining > 0.0) {
                val importedIndices = events.mapIndexedNotNull { index, event ->
                    if (event.workId == ActivityStatisticsFormat.IMPORT_WORK_ID && event.readDelta > 0.0) index else null
                }.sortedByDescending { events[it].date }

                for (idx in importedIndices) {
                    val event = events[idx]
                    if (event.readDelta >= remaining) {
                        events[idx] = event.copy(readDelta = event.readDelta - remaining)
                        remaining = 0.0
                        break
                    } else {
                        remaining -= event.readDelta
                        events[idx] = event.copy(readDelta = 0.0)
                    }
                }
            }
        }

        if (watchDeduct > 0.0) {
            var remaining = watchDeduct
            val matchingIndices = events.mapIndexedNotNull { index, event ->
                if (event.workId == workId && event.watchDelta > 0.0) index else null
            }.sortedByDescending { events[it].date }

            for (idx in matchingIndices) {
                val event = events[idx]
                if (event.watchDelta >= remaining) {
                    events[idx] = event.copy(watchDelta = event.watchDelta - remaining)
                    remaining = 0.0
                    break
                } else {
                    remaining -= event.watchDelta
                    events[idx] = event.copy(watchDelta = 0.0)
                }
            }

            if (remaining > 0.0) {
                val importedIndices = events.mapIndexedNotNull { index, event ->
                    if (event.workId == ActivityStatisticsFormat.IMPORT_WORK_ID && event.watchDelta > 0.0) index else null
                }.sortedByDescending { events[it].date }

                for (idx in importedIndices) {
                    val event = events[idx]
                    if (event.watchDelta >= remaining) {
                        events[idx] = event.copy(watchDelta = event.watchDelta - remaining)
                        remaining = 0.0
                        break
                    } else {
                        remaining -= event.watchDelta
                        events[idx] = event.copy(watchDelta = 0.0)
                    }
                }
            }
        }

        val cleaned = events.filterNot { it.readDelta <= 0.0 && it.watchDelta <= 0.0 }
        replaceAllEvents(cleaned)
    }

    fun loadEvents(): List<ActivityDeltaEvent> = dbHelper.loadActivityEvents()

    fun mergeEvents(newEvents: List<ActivityDeltaEvent>) {
        dbHelper.mergeActivityEvents(newEvents)
    }

    fun replaceAllEvents(events: List<ActivityDeltaEvent>) {
        dbHelper.replaceAllActivityEvents(events)
    }

    fun exportToFile(
        file: File,
        texts: StatsExportTexts = StatsExportTexts.english(),
        locale: java.util.Locale = java.util.Locale.ENGLISH,
    ) {
        val events = loadEvents()
        file.parentFile?.mkdirs()
        file.writeText(ActivityStatisticsFormat.buildExportText(events, texts, locale))
    }

    fun importFromFile(file: File): Int {
        if (!file.exists() || !file.isFile) return 0
        val text = file.readText()
        val events = ActivityStatisticsFormat.parseImportText(text)
        if (text.contains("format=${ActivityStatisticsFormat.FORMAT_VERSION}") ||
            text.contains("[Heatmap]")
        ) {
            replaceAllEvents(events)
        } else {
            mergeEvents(events)
        }
        return events.size
    }

    companion object {
        const val EXPORT_FILENAME = "activity_statistics.txt"
    }
}
