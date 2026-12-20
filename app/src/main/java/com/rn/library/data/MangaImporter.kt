package com.rn.library.data

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

internal data class ChapterImportResult(
    val file: ReaderFileImportResult, val chapters: Int, val duplicates: Int, val title: String
)

internal suspend fun importReaderChapters(
    context: Context, uris: List<Uri>, tree: Uri?, storage: ReaderStorage,
    progress: (String) -> Unit
): ChapterImportResult {
    var resultFile: File? = null
    try {
        return withContext(Dispatchers.IO) {
            val resolver = context.contentResolver
            fun name(uri: Uri): String = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0) else null
            } ?: error("Не удалось определить имя файла")
            val sources = uris.distinct().map { safeArchivePath(name(it)) to it }
                .sortedWith(compareBy(naturalOrder) { it.first })
            val textFormats = readerExtensions - setOf("pdf", "zip", "cbz")
            fun isText(path: String) = path.substringAfterLast('.').lowercase() in textFormats || path.endsWith(".fb2.zip", true)
            val text = sources.any { isText(it.first) }
            require(!text || sources.all { isText(it.first) }) { "Выберите отдельно текстовые файлы или страницы манги и PDF" }
            val title = sources.firstOrNull()?.first?.substringBeforeLast('.').orEmpty()
            val extension = if (text) "epub" else "cbz"
            val job = currentCoroutineContext()
            val base = if (storage == ReaderStorage.INTERNAL) context.filesDir
                else checkNotNull(context.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS)) { "Внешнее хранилище недоступно" }
            val folder = File(base, "reader_files").apply { check(mkdirs() || isDirectory) }
            val stage = File(folder, ".import-${UUID.randomUUID()}")
            val target = File(folder, "${UUID.randomUUID()}_collection.$extension")
            resultFile = target
            check(stage.mkdir())
            try {
                fun copySource(uri: Uri, suffix: String): File {
                    val file = File(stage, "input.$suffix")
                    checkNotNull(resolver.openInputStream(uri)).use { input ->
                        file.outputStream().use { out ->
                            val buffer = ByteArray(65536)
                            while (true) {
                                job.ensureActive()
                                val size = input.read(buffer)
                                if (size < 0) break
                                check(folder.usableSpace > 16L * 1024 * 1024 + size) { "Недостаточно места" }
                                out.write(buffer, 0, size)
                            }
                        }
                    }
                    return file
                }
                if (text) {
                    ChapterEpub(target, title) { job.ensureActive() }.use { epub ->
                        sources.forEachIndexed { index, (path, uri) ->
                            progress("${index + 1}/${sources.size} · $path")
                            val input = copySource(uri, path.substringAfterLast('.').lowercase())
                            epub.add(input, path.substringBeforeLast('.'))
                            input.delete()
                        }
                        epub.finish()
                    }
                    job.ensureActive()
                    return@withContext ChapterImportResult(
                        ReaderFileImportResult(target.absolutePath, "$title · ${sources.size} файлов.epub", storage),
                        sources.size, 0, title
                    )
                }
                val builder = MangaArchiveBuilder(stage, { job.ensureActive() }, progress)
                fun add(path: String, uri: Uri) {
                    if (!path.endsWith(".pdf", true)) {
                        builder.add(path) { resolver.openInputStream(uri) ?: error("Не удалось открыть $path") }
                        return
                    }
                    val input = copySource(uri, "pdf")
                    withPdf(input) { pdf ->
                        repeat(pdf.pageCount) { index ->
                            job.ensureActive()
                            builder.add(path.dropLast(4) + "/$index.png") { renderPdfPage(pdf, index).inputStream() }
                        }
                    }
                    input.delete()
                }
                if (tree != null) {
                    var count = 0
                    fun walk(id: String, prefix: String, depth: Int) {
                        job.ensureActive()
                        require(depth <= 32) { "Слишком много вложенных папок" }
                        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, id)
                        resolver.query(children, arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                            DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_MIME_TYPE), null, null, null)?.use { cursor ->
                            while (cursor.moveToNext()) {
                                job.ensureActive()
                                require(++count <= 50_000) { "Слишком много файлов" }
                                val childId = cursor.getString(0)
                                val path = prefix + safeArchivePath(cursor.getString(1))
                                if (cursor.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR) walk(childId, "$path/", depth + 1)
                                else add(path, DocumentsContract.buildDocumentUriUsingTree(tree, childId))
                            }
                        } ?: error("Нет доступа к папке")
                    }
                    walk(DocumentsContract.getTreeDocumentId(tree), "", 0)
                } else sources.forEachIndexed { index, (path, uri) ->
                    require(path.substringAfterLast('.').lowercase() in setOf("pdf", "zip", "cbz", "jpg", "jpeg", "png", "webp", "gif")) {
                        "Неподдерживаемый файл: $path"
                    }
                    val before = builder.pageCount
                    // Different SAF providers can supply the same display name.
                    // Give each archive its own parent while keeping loose pages together.
                    val group = if (path.substringAfterLast('.').lowercase() in setOf("zip", "cbz", "pdf"))
                        "$index/$path" else path
                    add(group, uri)
                    require(builder.pageCount > before) { "Не найдено страниц: $path" }
                }
                val chapters = builder.write(target)
                job.ensureActive()
                ChapterImportResult(ReaderFileImportResult(target.absolutePath, "Манга · $chapters глав.cbz", storage),
                    chapters, builder.duplicateChapters, title)
            } finally {
                stage.deleteRecursively()
            }
        }
    } catch (error: Throwable) {
        // withContext can be cancelled during the dispatch back to the caller.
        resultFile?.delete()
        throw error
    }
}
