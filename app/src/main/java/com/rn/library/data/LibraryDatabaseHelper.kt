package com.rn.library.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

/**
 * Локальное хранилище данных приложения на базе SQLite.
 * Работает 100% автономно на устройстве без интернета и внешних зависимостей.
 */
class LibraryDatabaseHelper private constructor(context: Context) :
    SQLiteOpenHelper(context.applicationContext, DATABASE_NAME, null, DATABASE_VERSION) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE $TABLE_WORKS (
                id TEXT PRIMARY KEY NOT NULL,
                title TEXT NOT NULL,
                description TEXT NOT NULL DEFAULT '',
                type TEXT NOT NULL,
                status TEXT NOT NULL,
                cover_path TEXT,
                cover_paths_json TEXT,
                chapters REAL,
                volumes REAL,
                book_chapters REAL,
                episodes REAL,
                seasons INTEGER,
                year INTEGER,
                year_period TEXT,
                country TEXT,
                series_type TEXT,
                manga_type TEXT,
                anime_season TEXT,
                abandoned_progress INTEGER,
                progress REAL,
                other_title TEXT,
                date_read TEXT,
                reread_dates_json TEXT,
                reading_periods_json TEXT,
                unit_progress_json TEXT,
                active_unit_index INTEGER,
                note TEXT,
                link TEXT,
                link2 TEXT,
                links_json TEXT,
                author TEXT,
                created_at INTEGER,
                updated_at INTEGER,
                genres_json TEXT,
                tags_json TEXT,
                reader_file_path TEXT,
                reader_storage TEXT,
                reader_location TEXT,
                reader_progress REAL
            );
            """.trimIndent()
        )

        db.execSQL("CREATE INDEX idx_works_type ON $TABLE_WORKS(type);")
        db.execSQL("CREATE INDEX idx_works_status ON $TABLE_WORKS(status);")
        db.execSQL("CREATE INDEX idx_works_updated_at ON $TABLE_WORKS(updated_at DESC);")

        db.execSQL(
            """
            CREATE TABLE $TABLE_ACTIVITY_EVENTS (
                date TEXT NOT NULL,
                work_id TEXT NOT NULL,
                read_delta REAL NOT NULL,
                watch_delta REAL NOT NULL,
                PRIMARY KEY (date, work_id)
            );
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_activity_work_id ON $TABLE_ACTIVITY_EVENTS(work_id);")
        db.execSQL("CREATE INDEX idx_activity_date ON $TABLE_ACTIVITY_EVENTS(date ASC);")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE $TABLE_WORKS ADD COLUMN created_at INTEGER")
            // Старые записи не имели даты добавления. Последнее известное изменение
            // является наиболее безопасной оценкой, а для совсем старых строк — now.
            db.execSQL(
                "UPDATE $TABLE_WORKS SET created_at = " +
                    "COALESCE(updated_at, CAST(strftime('%s','now') AS INTEGER) * 1000) " +
                    "WHERE created_at IS NULL"
            )
        }
        if (oldVersion < 3) {
            db.execSQL("ALTER TABLE $TABLE_WORKS ADD COLUMN reader_file_path TEXT")
            db.execSQL("ALTER TABLE $TABLE_WORKS ADD COLUMN reader_storage TEXT")
            db.execSQL("ALTER TABLE $TABLE_WORKS ADD COLUMN reader_location TEXT")
            db.execSQL("ALTER TABLE $TABLE_WORKS ADD COLUMN reader_progress REAL")
        }
    }

    // --- Операции с таблицей Works ---

    fun insertOrReplaceWork(work: Work): Boolean {
        return try {
            val cv = workToContentValues(work)
            val rowId = writableDatabase.insertWithOnConflict(
                TABLE_WORKS,
                null,
                cv,
                SQLiteDatabase.CONFLICT_REPLACE
            )
            rowId != -1L
        } catch (e: Exception) {
            e.printStackTrace()
            false
        }
    }

    fun insertOrReplaceWorks(works: List<Work>): Boolean {
        if (works.isEmpty()) return true
        val db = writableDatabase
        db.beginTransaction()
        return try {
            for (work in works) {
                val cv = workToContentValues(work)
                db.insertWithOnConflict(TABLE_WORKS, null, cv, SQLiteDatabase.CONFLICT_REPLACE)
            }
            db.setTransactionSuccessful()
            true
        } catch (e: Exception) {
            e.printStackTrace()
            false
        } finally {
            db.endTransaction()
        }
    }

    fun getAllWorks(): List<Work> {
        val list = mutableListOf<Work>()
        try {
            val db = readableDatabase
            db.query(
                TABLE_WORKS,
                null,
                null,
                null,
                null,
                null,
                "updated_at DESC"
            ).use { cursor ->
                while (cursor.moveToNext()) {
                    cursorToWork(cursor)?.let { list.add(it) }
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        return list
    }

    fun getWorkById(id: String): Work? {
        try {
            val db = readableDatabase
            db.query(
                TABLE_WORKS,
                null,
                "id = ?",
                arrayOf(id),
                null,
                null,
                null
            ).use { cursor ->
                if (cursor.moveToNext()) {
                    return cursorToWork(cursor)
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        return null
    }

    fun deleteWork(id: String): Boolean {
        return try {
            val deleted = writableDatabase.delete(TABLE_WORKS, "id = ?", arrayOf(id))
            deleted > 0
        } catch (e: Exception) {
            e.printStackTrace()
            false
        }
    }

    // --- Операции с таблицей Activity Events ---

    fun loadActivityEvents(): List<ActivityDeltaEvent> {
        val list = mutableListOf<ActivityDeltaEvent>()
        try {
            val db = readableDatabase
            db.query(
                TABLE_ACTIVITY_EVENTS,
                arrayOf("date", "work_id", "read_delta", "watch_delta"),
                null,
                null,
                null,
                null,
                "date ASC"
            ).use { cursor ->
                val dateIdx = cursor.getColumnIndex("date")
                val workIdIdx = cursor.getColumnIndex("work_id")
                val readIdx = cursor.getColumnIndex("read_delta")
                val watchIdx = cursor.getColumnIndex("watch_delta")
                while (cursor.moveToNext()) {
                    val dateStr = cursor.getString(dateIdx)
                    val workId = cursor.getString(workIdIdx)
                    val readDelta = cursor.getDouble(readIdx)
                    val watchDelta = cursor.getDouble(watchIdx)
                    val date = runCatching { LocalDate.parse(dateStr) }.getOrNull() ?: continue
                    list.add(
                        ActivityDeltaEvent(
                            date = date,
                            workId = workId,
                            readDelta = readDelta,
                            watchDelta = watchDelta
                        )
                    )
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        return list
    }

    fun appendActivityEvent(event: ActivityDeltaEvent) {
        if (event.readDelta == 0.0 && event.watchDelta == 0.0) return
        mergeActivityEvents(listOf(event))
    }

    fun mergeActivityEvents(newEvents: List<ActivityDeltaEvent>) {
        if (newEvents.isEmpty()) return
        val db = writableDatabase
        db.beginTransaction()
        try {
            for (event in newEvents) {
                if (event.readDelta == 0.0 && event.watchDelta == 0.0) continue
                val dateStr = event.date.toString()

                var existingRead = 0.0
                var existingWatch = 0.0
                var exists = false

                db.query(
                    TABLE_ACTIVITY_EVENTS,
                    arrayOf("read_delta", "watch_delta"),
                    "date = ? AND work_id = ?",
                    arrayOf(dateStr, event.workId),
                    null,
                    null,
                    null
                ).use { cursor ->
                    if (cursor.moveToNext()) {
                        exists = true
                        existingRead = cursor.getDouble(0)
                        existingWatch = cursor.getDouble(1)
                    }
                }

                val mergedRead = existingRead + event.readDelta
                val mergedWatch = existingWatch + event.watchDelta

                if (mergedRead <= 0.0 && mergedWatch <= 0.0) {
                    if (exists) {
                        db.delete(
                            TABLE_ACTIVITY_EVENTS,
                            "date = ? AND work_id = ?",
                            arrayOf(dateStr, event.workId)
                        )
                    }
                } else {
                    val cv = ContentValues().apply {
                        put("date", dateStr)
                        put("work_id", event.workId)
                        put("read_delta", mergedRead)
                        put("watch_delta", mergedWatch)
                    }
                    db.insertWithOnConflict(
                        TABLE_ACTIVITY_EVENTS,
                        null,
                        cv,
                        SQLiteDatabase.CONFLICT_REPLACE
                    )
                }
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun replaceAllActivityEvents(events: List<ActivityDeltaEvent>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete(TABLE_ACTIVITY_EVENTS, null, null)
            for (e in events) {
                if (e.readDelta <= 0.0 && e.watchDelta <= 0.0) continue
                val cv = ContentValues().apply {
                    put("date", e.date.toString())
                    put("work_id", e.workId)
                    put("read_delta", e.readDelta)
                    put("watch_delta", e.watchDelta)
                }
                db.insertWithOnConflict(
                    TABLE_ACTIVITY_EVENTS,
                    null,
                    cv,
                    SQLiteDatabase.CONFLICT_REPLACE
                )
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    // --- Маппинг данных Work <-> SQLite ---

    private fun workToContentValues(work: Work): ContentValues {
        return ContentValues().apply {
            put("id", work.id)
            put("title", work.title)
            put("description", work.description)
            put("type", work.type.name)
            put("status", work.status.name)
            put("cover_path", work.coverPath)
            put("cover_paths_json", work.coverPaths.toJsonString())
            put("chapters", work.chapters)
            put("volumes", work.volumes)
            put("book_chapters", work.bookChapters)
            put("episodes", work.episodes)
            put("seasons", work.seasons)
            put("year", work.year)
            put("year_period", work.yearPeriod)
            put("country", work.country)
            put("series_type", work.seriesType?.name)
            put("manga_type", work.mangaType?.name)
            put("anime_season", work.animeSeason?.name)
            put("abandoned_progress", work.abandonedProgress)
            put("progress", work.progress)
            put("other_title", work.otherTitle)
            put("date_read", work.dateRead)
            put("reread_dates_json", work.rereadDates.toJsonString())
            put("reading_periods_json", work.readingPeriods.toReadingPeriodsJson())
            put("unit_progress_json", work.unitProgress.toUnitProgressJson())
            put("active_unit_index", work.activeUnitIndex)
            put("note", work.note)
            put("link", work.link)
            put("link2", work.link2)
            put("links_json", work.links.toJsonString())
            put("author", work.author)
            put("created_at", work.createdAt)
            put("updated_at", work.updatedAt)
            put("genres_json", work.genres.toJsonString())
            put("tags_json", work.tags.toJsonString())
            put("reader_file_path", work.readerFilePath)
            put("reader_storage", work.readerStorage.name)
            put("reader_location", work.readerLocation)
            put("reader_progress", work.readerProgress)
        }
    }

    private fun cursorToWork(cursor: Cursor): Work? {
        return runCatching {
            val id = cursor.getStringOrNull("id") ?: return null
            val title = cursor.getStringOrNull("title") ?: return null
            val typeStr = cursor.getStringOrNull("type") ?: return null
            val type = runCatching { WorkType.valueOf(typeStr) }.getOrNull() ?: WorkType.BOOK
            val statusStr = cursor.getStringOrNull("status") ?: return null
            val status = runCatching { WorkStatus.valueOf(statusStr) }.getOrNull() ?: WorkStatus.IN_PLANS

            Work(
                id = id,
                title = title,
                description = cursor.getStringOrNull("description").orEmpty(),
                type = type,
                coverPath = cursor.getStringOrNull("cover_path"),
                coverPaths = parseStringList(cursor.getStringOrNull("cover_paths_json")),
                chapters = cursor.getDoubleOrNull("chapters"),
                volumes = cursor.getDoubleOrNull("volumes"),
                bookChapters = cursor.getDoubleOrNull("book_chapters"),
                episodes = cursor.getDoubleOrNull("episodes"),
                seasons = cursor.getIntOrNull("seasons"),
                year = cursor.getIntOrNull("year"),
                yearPeriod = cursor.getStringOrNull("year_period"),
                country = cursor.getStringOrNull("country"),
                status = status,
                seriesType = cursor.getStringOrNull("series_type")?.let { runCatching { SeriesType.valueOf(it) }.getOrNull() },
                mangaType = cursor.getStringOrNull("manga_type")?.let { runCatching { MangaType.valueOf(it) }.getOrNull() },
                animeSeason = cursor.getStringOrNull("anime_season")?.let { runCatching { AnimeSeason.valueOf(it) }.getOrNull() },
                abandonedProgress = cursor.getIntOrNull("abandoned_progress"),
                progress = cursor.getDoubleOrNull("progress"),
                otherTitle = cursor.getStringOrNull("other_title"),
                dateRead = cursor.getStringOrNull("date_read"),
                rereadDates = parseStringList(cursor.getStringOrNull("reread_dates_json")),
                readingPeriods = parseReadingPeriods(cursor.getStringOrNull("reading_periods_json")),
                unitProgress = parseUnitProgress(cursor.getStringOrNull("unit_progress_json")),
                activeUnitIndex = cursor.getIntOrNull("active_unit_index"),
                note = cursor.getStringOrNull("note"),
                link = cursor.getStringOrNull("link"),
                link2 = cursor.getStringOrNull("link2"),
                links = parseStringList(cursor.getStringOrNull("links_json")),
                author = cursor.getStringOrNull("author"),
                createdAt = cursor.getLongOrNull("created_at"),
                updatedAt = cursor.getLongOrNull("updated_at"),
                genres = parseStringList(cursor.getStringOrNull("genres_json")),
                tags = parseStringList(cursor.getStringOrNull("tags_json")),
                readerFilePath = cursor.getStringOrNull("reader_file_path"),
                readerStorage = cursor.getStringOrNull("reader_storage")?.let {
                    runCatching { ReaderStorage.valueOf(it) }.getOrNull()
                } ?: ReaderStorage.INTERNAL,
                readerLocation = cursor.getStringOrNull("reader_location"),
                readerProgress = cursor.getDoubleOrNull("reader_progress")?.toFloat()
            )
        }.getOrNull()
    }

    private fun Cursor.getStringOrNull(columnName: String): String? {
        val idx = getColumnIndex(columnName)
        return if (idx >= 0 && !isNull(idx)) getString(idx) else null
    }

    private fun Cursor.getIntOrNull(columnName: String): Int? {
        val idx = getColumnIndex(columnName)
        return if (idx >= 0 && !isNull(idx)) getInt(idx) else null
    }

    private fun Cursor.getLongOrNull(columnName: String): Long? {
        val idx = getColumnIndex(columnName)
        return if (idx >= 0 && !isNull(idx)) getLong(idx) else null
    }

    private fun Cursor.getDoubleOrNull(columnName: String): Double? {
        val idx = getColumnIndex(columnName)
        return if (idx >= 0 && !isNull(idx)) getDouble(idx) else null
    }

    private fun List<String>.toJsonString(): String {
        val arr = JSONArray()
        forEach { arr.put(it) }
        return arr.toString()
    }

    private fun parseStringList(json: String?): List<String> {
        if (json.isNullOrBlank()) return emptyList()
        return try {
            val arr = JSONArray(json)
            val list = ArrayList<String>(arr.length())
            for (i in 0 until arr.length()) {
                list.add(arr.getString(i))
            }
            list
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun List<ReadingPeriod>.toReadingPeriodsJson(): String {
        val arr = JSONArray()
        forEach { period ->
            val obj = JSONObject()
            obj.put("start", period.startDate)
            period.endDate?.let { obj.put("end", it) }
            arr.put(obj)
        }
        return arr.toString()
    }

    private fun parseReadingPeriods(json: String?): List<ReadingPeriod> {
        if (json.isNullOrBlank()) return emptyList()
        return try {
            val arr = JSONArray(json)
            val list = ArrayList<ReadingPeriod>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val start = obj.getString("start")
                val end = obj.optString("end").takeIf { it.isNotBlank() && it != "null" }
                list.add(ReadingPeriod(startDate = start, endDate = end))
            }
            list
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun List<UnitProgress>.toUnitProgressJson(): String {
        val arr = JSONArray()
        forEach { unit ->
            val obj = JSONObject()
            obj.put("name", unit.unitName)
            obj.put("completed", unit.completed)
            if (unit.total != null) {
                obj.put("total", unit.total)
            }
            arr.put(obj)
        }
        return arr.toString()
    }

    private fun parseUnitProgress(json: String?): List<UnitProgress> {
        if (json.isNullOrBlank()) return emptyList()
        return try {
            val arr = JSONArray(json)
            val list = ArrayList<UnitProgress>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val name = obj.getString("name")
                val completed = obj.getDouble("completed")
                val total = if (obj.has("total") && !obj.isNull("total")) obj.getDouble("total") else null
                list.add(UnitProgress(unitName = name, completed = completed, total = total))
            }
            list
        } catch (_: Exception) {
            emptyList()
        }
    }

    companion object {
        private const val DATABASE_NAME = "library.db"
        private const val DATABASE_VERSION = 3

        const val TABLE_WORKS = "works"
        const val TABLE_ACTIVITY_EVENTS = "activity_events"

        @Volatile
        private var instance: LibraryDatabaseHelper? = null

        fun getInstance(context: Context): LibraryDatabaseHelper {
            return instance ?: synchronized(this) {
                instance ?: LibraryDatabaseHelper(context.applicationContext).also { instance = it }
            }
        }
    }
}
