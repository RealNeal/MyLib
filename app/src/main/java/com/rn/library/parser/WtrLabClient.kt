package com.rn.library.parser

import com.rn.library.data.WorkType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

object WtrLabClient {
    private const val BASE_URL = "https://wtr-lab.com"
    private const val API_BASE = "https://wtr-lab.com/api"
    private const val USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"

    private val recentMetadataCache = ConcurrentHashMap<Long, ParsedWorkMetadata>()
    private val searchFallbackCache = ConcurrentHashMap<Long, ParsedWorkMetadata>()
    private val slugCache = ConcurrentHashMap<Long, String>()

    fun isWtrLabUrl(url: String): Boolean {
        return url.contains("wtr-lab.com", ignoreCase = true) && url.contains("/novel/", ignoreCase = true)
    }

    fun parseWtrLabId(url: String): Long? {
        val regex = Regex("""wtr-lab\.com/(?:[a-zA-Z]{2}/)?novel/(\d+)(?:/([a-zA-Z0-9_\-]+))?""", RegexOption.IGNORE_CASE)
        val match = regex.find(url.trim()) ?: return null
        val id = match.groupValues.getOrNull(1)?.toLongOrNull() ?: return null
        val slug = match.groupValues.getOrNull(2)
        if (!slug.isNullOrBlank()) {
            slugCache[id] = slug
        }
        return id
    }

    fun clearCache() {
        recentMetadataCache.clear()
        searchFallbackCache.clear()
        slugCache.clear()
    }

    suspend fun search(query: String): Result<List<ShikimoriSearchResult>> = withContext(Dispatchers.IO) {
        try {
            val jsonPayload = JSONObject().put("text", query.trim()).toString()
            val json = postJson("$API_BASE/search", jsonPayload)
                ?: return@withContext Result.failure(Exception("Пустой ответ от WTR-LAB"))
            val data = json.optJSONArray("data") ?: return@withContext Result.success(emptyList())

            val list = mutableListOf<ShikimoriSearchResult>()
            for (i in 0 until data.length()) {
                val item = data.optJSONObject(i) ?: continue
                val id = item.optLong("id")
                val slug = item.optString("slug").orEmpty()
                if (slug.isNotBlank()) {
                    slugCache[id] = slug
                }

                val dataObj = item.optJSONObject("data")
                val rawObj = dataObj?.optJSONObject("raw")

                val enTitle = cleanWtrTitle(dataObj?.optString("title").orEmpty())
                val rawTitle = rawObj?.optString("title").orEmpty().trim()
                val mainTitle = enTitle.ifBlank { cleanWtrTitle(rawTitle) }
                val subTitle = if (rawTitle.isNotBlank() && rawTitle != mainTitle) rawTitle else ""

                val rawImage = dataObj?.optString("image").orEmpty()
                // Strip size query params (?w=180&h=240) to get high quality original image
                val coverUrl = if (rawImage.isNotBlank()) {
                    rawImage.substringBefore("?")
                } else null

                val chapters = item.optInt("chapter_count").takeIf { it > 0 }
                val desc = dataObj?.optString("description").orEmpty()
                    .ifBlank { rawObj?.optString("description").orEmpty() }
                val author = dataObj?.optString("author").orEmpty()
                    .ifBlank { rawObj?.optString("author").orEmpty() }
                    .takeIf { it.isNotBlank() }

                val altTitles = mutableListOf<String>()
                if (subTitle.isNotBlank()) {
                    altTitles.add(subTitle)
                }

                val metadata = ParsedWorkMetadata(
                    title = mainTitle,
                    alternativeTitles = altTitles.distinct(),
                    description = ParserUtils.cleanDescription(decodeWtrTokens(desc)),
                    type = WorkType.BOOK,
                    year = null,
                    coverUrl = coverUrl,
                    author = ParserUtils.sanitizeAuthor(author),
                    bookChapters = chapters?.toDouble(),
                    link = "$BASE_URL/en/novel/$id/$slug",
                    source = MediaSource.WTRLAB
                )
                searchFallbackCache[id] = metadata

                list.add(
                    ShikimoriSearchResult(
                        id = id,
                        name = mainTitle,
                        russian = subTitle,
                        kind = "novel",
                        year = null,
                        coverUrl = coverUrl,
                        episodes = null,
                        chapters = chapters,
                        volumes = null,
                        targetType = WorkType.BOOK,
                        endpoint = "novel",
                        url = "$BASE_URL/en/novel/$id/$slug",
                        source = MediaSource.WTRLAB,
                        stringId = id.toString()
                    )
                )
            }
            Result.success(list)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun fetchDetails(novelId: Long): Result<ParsedWorkMetadata> = withContext(Dispatchers.IO) {
        try {
            // Check cache first
            val cached = recentMetadataCache[novelId]
            if (cached != null) {
                return@withContext Result.success(cached)
            }

            // Fetch the novel web page to get full genres, tags, and __NEXT_DATA__
            val slug = slugCache[novelId].orEmpty()
            val targetUrl = "$BASE_URL/en/novel/$novelId/${slug.ifBlank { "novel" }}"

            val html = fetchHtml(targetUrl)
            if (html != null) {
                val meta = parseNovelHtml(novelId, html, targetUrl)
                recentMetadataCache[novelId] = meta
                return@withContext Result.success(meta)
            }

            val fallback = searchFallbackCache[novelId]
            if (fallback != null) {
                return@withContext Result.success(fallback)
            }

            Result.failure(Exception("Не удалось найти данные новеллы на WTR-LAB"))
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    internal fun parseNovelHtml(novelId: Long, html: String, requestedUrl: String): ParsedWorkMetadata {
        val nextDataRaw = Regex("""<script[^>]*id=['"]__NEXT_DATA__['"][^>]*>([\s\S]*?)</script>""", RegexOption.IGNORE_CASE)
            .find(html)?.groupValues?.get(1)
        val nextJson = nextDataRaw?.let { runCatching { JSONObject(it) }.getOrNull() }
        val pageProps = nextJson?.optJSONObject("props")?.optJSONObject("pageProps")
        val serieData = pageProps?.optJSONObject("serie")?.optJSONObject("serie_data")
        val dataObj = serieData?.optJSONObject("data")
        val rawObj = serieData?.optJSONObject("raw")

        val h1Title = Regex("""<h1[^>]*>([\s\S]*?)</h1>""", RegexOption.IGNORE_CASE)
            .find(html)?.groupValues?.get(1)
            ?.replace(Regex("""<[^>]+>"""), " ")
        val ogTitle = Regex("""<meta[^>]*property=['"]og:title['"][^>]*content=['"]([^'"]+)['"]""", RegexOption.IGNORE_CASE)
            .find(html)?.groupValues?.get(1)
            ?.replace(" - WTR-LAB", "")
            ?.replace(Regex("""^Read\s+""", RegexOption.IGNORE_CASE), "")
            ?.replace(Regex("""\s*RAW English Translation$""", RegexOption.IGNORE_CASE), "")

        val jsonEnTitle = dataObj?.optString("title").orEmpty()
        val rawOrigTitle = sanitizeBasicControlChars(rawObj?.optString("title").orEmpty())
        val mainTitle = cleanWtrTitle(jsonEnTitle)
            .ifBlank { cleanWtrTitle(h1Title.orEmpty()) }
            .ifBlank { cleanWtrTitle(ogTitle.orEmpty()) }
            .ifBlank { cleanWtrTitle(rawOrigTitle) }
            .ifBlank { "Novel #$novelId" }

        val altTitles = mutableListOf<String>()
        if (rawOrigTitle.isNotBlank() && !rawOrigTitle.equals(mainTitle, ignoreCase = true)) {
            altTitles.add(rawOrigTitle)
        }
        h1Title?.let { cleanWtrTitle(it) }?.takeIf { it.isNotBlank() && !it.equals(mainTitle, ignoreCase = true) && !altTitles.contains(it) }
            ?.let { altTitles.add(it) }

        val jsonDesc = dataObj?.optString("description").orEmpty()
        val htmlDesc = Regex("""<div[^>]*class=['"][^'"]*(?:raw-description|description|synopsis)[^'"]*['"][^>]*>([\s\S]*?)</div>""", RegexOption.IGNORE_CASE)
            .find(html)?.groupValues?.get(1)
        val ogDesc = Regex("""<meta[^>]*property=['"]og:description['"][^>]*content=['"]([^'"]+)['"]""", RegexOption.IGNORE_CASE)
            .find(html)?.groupValues?.get(1).orEmpty().replace(" - WTR-LAB", "")
        val rawDesc = when {
            jsonDesc.isNotBlank() -> decodeWtrTokens(jsonDesc)
            !htmlDesc.isNullOrBlank() -> decodeWtrTokens(htmlDesc)
            else -> decodeWtrTokens(ogDesc)
        }
        val desc = ParserUtils.cleanDescription(rawDesc)

        val jsonCover = dataObj?.optString("image")?.takeIf { it.isNotBlank() && it != "null" }
        val ogImg = Regex("""<meta[^>]*property=['"]og:image['"][^>]*content=['"]([^'"]+)['"]""", RegexOption.IGNORE_CASE)
            .find(html)?.groupValues?.get(1)
        val rawCover = jsonCover ?: ogImg?.substringBefore("?")
        val coverUrl = when {
            rawCover.isNullOrBlank() -> null
            rawCover.startsWith("http") -> rawCover
            rawCover.startsWith("/") -> "$BASE_URL$rawCover"
            else -> rawCover
        }

        val jsonAuthor = serieData?.optString("author")?.takeIf { it.isNotBlank() && it != "null" }
        val authorMatch = Regex("""Author[^<]*<[^>]+>([^<]+)<""").find(html)?.groupValues?.get(1)
        val author = ParserUtils.sanitizeAuthor(jsonAuthor ?: authorMatch)

        val jsonChapters = serieData?.optInt("chapter_count", 0)?.takeIf { it > 0 }
            ?: serieData?.optInt("raw_chapter_count", 0)?.takeIf { it > 0 }
        val htmlChapters = Regex("""(\d+)\s*Chapters""", RegexOption.IGNORE_CASE)
            .find(html)?.groupValues?.get(1)?.toIntOrNull()
        val chapters = (jsonChapters ?: htmlChapters)?.toDouble()

        val genres = mutableListOf<String>()
        Regex("""<a[^>]*href=['"][^'"]*(?:novel-list\?genre=\d+|/genre/)[^'"]*['"][^>]*>([\s\S]*?)</a>""", RegexOption.IGNORE_CASE)
            .findAll(html).forEach { m ->
                val rawG = ParserUtils.cleanText(m.groupValues[1].replace(Regex("""<[^>]+>"""), " "))
                val formatted = formatGenreSlug(rawG)
                if (formatted.isNotBlank() && genres.none { it.equals(formatted, ignoreCase = true) }) {
                    genres.add(formatted)
                }
            }

        val tags = mutableListOf<String>()
        pageProps?.optJSONArray("tags")?.let { arr ->
            for (i in 0 until arr.length()) {
                val t = ParserUtils.cleanText(arr.optJSONObject(i)?.optString("title").orEmpty())
                if (t.isNotBlank() && tags.none { it.equals(t, ignoreCase = true) }) {
                    tags.add(t)
                }
            }
        }
        Regex("""<a[^>]*href=['"][^'"]*(?:novel-finder\?ti=\d+|/tag/)[^'"]*['"][^>]*>([\s\S]*?)</a>""", RegexOption.IGNORE_CASE)
            .findAll(html).forEach { m ->
                val t = ParserUtils.cleanText(m.groupValues[1].replace(Regex("""<[^>]+>"""), " "))
                if (t.isNotBlank() && tags.none { it.equals(t, ignoreCase = true) }) {
                    tags.add(t)
                }
            }

        val resolvedSlug = serieData?.optString("slug")?.takeIf { it.isNotBlank() && it != "null" }
        val resolvedLink = if (resolvedSlug != null) "$BASE_URL/en/novel/$novelId/$resolvedSlug" else requestedUrl

        return ParsedWorkMetadata(
            title = mainTitle,
            alternativeTitles = altTitles.distinct(),
            description = desc,
            type = WorkType.BOOK,
            year = null,
            coverUrl = coverUrl,
            author = author,
            bookChapters = chapters,
            genres = ParserUtils.normalizeChips(genres),
            tags = ParserUtils.normalizeChips(tags),
            link = resolvedLink,
            source = MediaSource.WTRLAB
        )
    }

    private fun formatGenreSlug(raw: String): String {
        val cleaned = raw.trim()
        if (cleaned.isBlank()) return ""
        return if (!cleaned.contains(' ') && cleaned.contains('-')) {
            cleaned.split('-').filter { it.isNotBlank() }.joinToString(" ") { part ->
                part.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
            }
        } else {
            cleaned.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
        }
    }

    private fun sanitizeBasicControlChars(input: String): String {
        return input
            .replace(Regex("""[\u0000-\u001F\u007F\u200B-\u200F\u202A-\u202E\u2060\uFEFF\uFFFD]"""), "")
            .replace(Regex("""\s+"""), " ")
            .trim()
    }

    internal fun decodeWtrTokens(input: String): String {
        if (input.isBlank()) return ""
        // WTR-LAB masks trademarked/franchise terms as %{Generic Label|Base64EncodedOriginal}
        val replaced = Regex("""%\{([^|{}]+)\|([A-Za-z0-9+/=_-]+)\}""").replace(input) { match ->
            val fallbackLabel = match.groupValues[1].trim()
            val b64 = match.groupValues[2].trim()
            val decoded = decodeBase64Utf8(b64)
            if (!decoded.isNullOrBlank() && decoded.none { it < ' ' || it == '\uFFFD' }) {
                decoded.trim()
            } else {
                fallbackLabel
            }
        }
        return Regex("""%\{([^|{}]+)\}""").replace(replaced) { it.groupValues[1].trim() }
    }

    internal fun cleanWtrTitle(raw: String): String {
        if (raw.isBlank()) return ""
        var s = decodeWtrTokens(raw)
        s = ParserUtils.cleanText(s)
        // Strip zero-width, control, replacement chars, and CJK decorative brackets/markers often leaked in MTL titles
        s = s
            .replace(Regex("""[\u0000-\u001F\u007F\u200B-\u200F\u202A-\u202E\u2060\uFEFF\uFFFD]"""), "")
            .replace("【", "[").replace("】", "]")
            .replace("《", "").replace("》", "")
            .replace("「", "").replace("」", "")
            .replace("『", "").replace("』", "")
            .replace("：", ": ").replace("！", "! ").replace("？", "? ")
            .replace("（", " (").replace("）", ") ")
            .replace(Regex("""^[*\-–—•·|~_#]+\s*"""), "")
            .replace(Regex("""\s*[*\-–—•·|~_#]+$"""), "")
            .replace(Regex("""\s+([,:;!?])"""), "$1")
            .replace(Regex("""\s+"""), " ")
            .trim()
        return s
    }

    private fun decodeBase64Utf8(token: String): String? {
        return try {
            val std = token.replace('-', '+').replace('_', '/')
            val rem = std.length % 4
            val padded = if (rem == 0) std else std + "=".repeat(4 - rem)
            val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
            val out = java.io.ByteArrayOutputStream()
            var buffer = 0
            var bits = 0
            for (ch in padded) {
                if (ch == '=') break
                val val6 = alphabet.indexOf(ch)
                if (val6 < 0) return null
                buffer = (buffer shl 6) or val6
                bits += 6
                if (bits >= 8) {
                    bits -= 8
                    out.write((buffer shr bits) and 0xFF)
                }
            }
            out.toString("UTF-8")
        } catch (_: Exception) {
            null
        }
    }

    private fun postJson(urlStr: String, jsonBody: String): JSONObject? {
        return try {
            val connection = URL(urlStr).openConnection() as HttpURLConnection
            connection.requestMethod = "POST"
            connection.doOutput = true
            connection.setRequestProperty("User-Agent", USER_AGENT)
            connection.setRequestProperty("Accept", "application/json")
            connection.setRequestProperty("Content-Type", "application/json")
            connection.setRequestProperty("Referer", "$BASE_URL/")
            connection.connectTimeout = 12000
            connection.readTimeout = 15000
            connection.outputStream.bufferedWriter().use { it.write(jsonBody) }
            if (connection.responseCode in 200..299) {
                val text = connection.inputStream.bufferedReader().use { it.readText() }
                JSONObject(text)
            } else null
        } catch (e: Exception) {
            null
        }
    }

    private fun fetchHtml(urlString: String): String? {
        var currentUrl = urlString
        for (i in 0 until 5) {
            val url = URL(currentUrl)
            val conn = url.openConnection() as HttpURLConnection
            try {
                conn.instanceFollowRedirects = false
                conn.setRequestProperty("User-Agent", USER_AGENT)
                conn.setRequestProperty("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                conn.setRequestProperty("Referer", "$BASE_URL/")
                conn.connectTimeout = 12000
                conn.readTimeout = 15000

                val code = conn.responseCode
                if (code in 300..399) {
                    val loc = conn.getHeaderField("Location") ?: return null
                    currentUrl = if (loc.startsWith("http")) loc else "$BASE_URL$loc"
                    continue
                }
                if (code in 200..299) {
                    return conn.inputStream.bufferedReader().use { it.readText() }
                }
                return null
            } catch (e: Exception) {
                return null
            } finally {
                conn.disconnect()
            }
        }
        return null
    }
}
