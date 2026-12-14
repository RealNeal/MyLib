package com.rn.library.data

import android.content.Context
import com.rn.library.R

/**
 * Имена папок, которые создаются при экспорте библиотеки.
 * Заполняются в UI из строковых ресурсов, поэтому бэкап создаётся
 * на том языке, который выбран в приложении.
 */
data class ExportFolders(
    val books: String,
    val anime: String,
    val manga: String,
    val series: String,
    val bookCovers: String,
    val animeCovers: String,
    val mangaCovers: String,
    val seriesCovers: String,
) {
    fun forType(type: WorkType): String = when (type) {
        WorkType.BOOK -> books
        WorkType.ANIME -> anime
        WorkType.MANGA -> manga
        WorkType.SERIES -> series
    }

    fun coversForType(type: WorkType): String = when (type) {
        WorkType.BOOK -> bookCovers
        WorkType.ANIME -> animeCovers
        WorkType.MANGA -> mangaCovers
        WorkType.SERIES -> seriesCovers
    }

    companion object {
        fun from(context: Context): ExportFolders = ExportFolders(
            books = context.getString(R.string.export_folder_books),
            anime = context.getString(R.string.export_folder_anime),
            manga = context.getString(R.string.export_folder_manga),
            series = context.getString(R.string.export_folder_series),
            bookCovers = context.getString(R.string.book_covers_folder),
            animeCovers = context.getString(R.string.anime_covers_folder),
            mangaCovers = context.getString(R.string.manga_covers_folder),
            seriesCovers = context.getString(R.string.series_covers_folder),
        )
    }
}
