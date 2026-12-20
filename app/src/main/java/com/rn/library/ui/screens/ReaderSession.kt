package com.rn.library.ui.screens

import android.graphics.Typeface
import android.util.LruCache
import com.rn.library.data.ReaderBook
import java.io.File
import java.lang.ref.SoftReference
import java.util.Locale

/** Keep only the most recent publication, reclaimable under memory pressure.
 * No activity, cursor, progress, notes or Compose state is retained here.
 */
internal class ReaderSession private constructor(private val key: Key, val book: ReaderBook) {
    val layouts = LruCache<ReaderMetrics, PageTable>(2)
    private val fonts = LruCache<String, Typeface>(6)

    fun font(name: String, load: () -> Typeface): Typeface =
        fonts.get(name) ?: load().also { fonts.put(name, it) }

    private data class Key(
        val file: File, val bytes: Long, val modified: Long, val cover: String?,
        val coverModified: Long, val locale: Locale
    )

    companion object {
        @Volatile private var last: SoftReference<ReaderSession>? = null

        fun open(file: File, cover: String?, load: () -> ReaderBook): ReaderSession {
            val stamp = cover?.takeUnless { it.startsWith("content:") }?.let { File(it).lastModified() } ?: 0L
            val key = Key(file, file.length(), file.lastModified(), cover, stamp, Locale.getDefault())
            last?.get()?.takeIf { it.key == key }?.let { return it }
            return ReaderSession(key, load()).also { last = SoftReference(it) }
        }
    }
}
