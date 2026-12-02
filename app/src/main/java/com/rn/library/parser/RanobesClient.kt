package com.rn.library.parser

import com.rn.library.data.WorkType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

object RanobesClient {
    private const val USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"

    fun getBaseUrl(): String = ParserDomainManager.getDomain(ParserDomainManager.SOURCE_RANOBES)

    fun isRanobesUrl(url: String): Boolean {
        return Regex("""ranobes\.[a-z]+/(?:novels|ranobe)/""", RegexOption.IGNORE_CASE).containsMatchIn(url)
    }

    fun parseRanobesNovelId(url: String): Long? {
        val regex = Regex("""ranobes\.[a-z]+/(?:novels|ranobe)/(\d+)""", RegexOption.IGNORE_CASE)
        return regex.find(url.trim())?.groupValues?.get(1)?.toLongOrNull()
    }

    suspend fun search(query: String): Result<List<ShikimoriSearchResult>> = withContext(Dispatchers.IO) {
        try {
            val cleanQuery = query.replace(Regex("""\([^)]*\)|\[[^\]]*\]"""), "").trim().ifBlank { query.trim() }
            val encoded = URLEncoder.encode(cleanQuery, "UTF-8")
            val html = fetchHtml("/search/$encoded/")
                ?: return@withContext Result.failure(Exception("Пустой ответ от Ranobes"))

            val list = mutableListOf<ShikimoriSearchResult>()
            val itemRegex = Regex(
                """<h[1-4]\b[^>]*class=["'][^"']*title[^"']*["'][^>]*>\s*<a\b[^>]*href=["']([^"']*(?:novels|ranobe)/(\d+)-([^"']*?)\.html)["'][^>]*>([\s\S]*?)</a>""",
                RegexOption.IGNORE_CASE
            )
            val coverRegex = Regex("""background-image:\s*url\(['"]?([^'"\)]+)['"]?\)""")

            // Split by articles
            val articleBlocks = html.split("<article")
            for (block in articleBlocks.drop(1)) {
                val match = itemRegex.find(block) ?: continue
                val fullUrl = match.groupValues[1]
                val novelId = match.groupValues[2].toLongOrNull() ?: continue
                val title = ParserUtils.cleanText(match.groupValues[4])
                if (title.isBlank()) continue

                val rawCover = coverRegex.find(block)?.groupValues?.get(1)?.trim('\'', '"')
                val cover = ParserUtils.upgradeCoverUrl(rawCover)

                // Try to find chapter count in the block
                val chapters = Regex("""(\d+)\+?\s*chapters""", RegexOption.IGNORE_CASE)
                    .find(block)?.groupValues?.get(1)?.toIntOrNull()

                list.add(
                    ShikimoriSearchResult(
                        id = novelId,
                        name = title,
                        russian = "",
                        kind = "novel",
                        year = null,
                        coverUrl = cover,
                        episodes = null,
                        chapters = chapters,
                        volumes = null,
                        targetType = WorkType.BOOK,
                        endpoint = "novels",
                        url = if (fullUrl.startsWith("http")) fullUrl else "${getBaseUrl()}$fullUrl",
                        source = MediaSource.RANOBES,
                        stringId = fullUrl
                    )
                )
            }

            // Fallback global regex if blocks didn't match
            if (list.isEmpty()) {
                val matches = itemRegex.findAll(html)
                for (m in matches) {
                    val fullUrl = m.groupValues[1]
                    val novelId = m.groupValues[2].toLongOrNull() ?: continue
                    val title = ParserUtils.cleanText(m.groupValues[4])
                    if (title.isBlank()) continue

                    list.add(
                        ShikimoriSearchResult(
                            id = novelId,
                            name = title,
                            russian = "",
                            kind = "novel",
                            year = null,
                            coverUrl = null,
                            episodes = null,
                            chapters = null,
                            volumes = null,
                            targetType = WorkType.BOOK,
                            endpoint = "novels",
                            url = if (fullUrl.startsWith("http")) fullUrl else "${getBaseUrl()}$fullUrl",
                            source = MediaSource.RANOBES,
                            stringId = fullUrl
                        )
                    )
                }
            }

            Result.success(list)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun fetchDetails(urlOrId: String): Result<ParsedWorkMetadata> = withContext(Dispatchers.IO) {
        try {
            val targetUrl = when {
                urlOrId.startsWith("http") -> urlOrId
                urlOrId.startsWith("/") -> "${getBaseUrl()}$urlOrId"
                urlOrId.toLongOrNull() != null -> "${getBaseUrl()}/novels/$urlOrId-novel.html"
                else -> "${getBaseUrl()}/novels/$urlOrId"
            }

            val html = fetchHtml(targetUrl)
                ?: return@withContext Result.failure(Exception("Не удалось загрузить новеллу с Ranobes"))

            // Clean title before first '•' and strip "— Novel | Ranobes"
            fun stripRanobesSuffix(raw: String): String {
                return raw.replace(Regex("""\s*[—–-]\s*Novel\s*\|\s*Ranobes.*$""", RegexOption.IGNORE_CASE), "")
                    .replace(Regex("""\s*\|\s*Ranobes.*$""", RegexOption.IGNORE_CASE), "")
                    .trim()
            }

            val h1Match = Regex("""<h1\b[^>]*class=["'][^"']*title[^"']*["'][^>]*>([\s\S]*?)</h1>""", RegexOption.IGNORE_CASE).find(html)
                ?: Regex("""<h1\b[^>]*>([\s\S]*?)</h1>""", RegexOption.IGNORE_CASE).find(html)
            val h1Raw = h1Match?.groupValues?.get(1)
            val h1MainRaw = h1Raw?.replace(Regex("""<span[^>]*class=["']subtitle["'][^>]*>[\s\S]*?</span>""", RegexOption.IGNORE_CASE), "")
                ?.replace(Regex("""<[^>]+>"""), " ")
                ?.replace("•", "")
                ?.trim()

            val ogTitleRaw = Regex("""<meta\s+property="og:title"\s+content="([^"]+)"""", RegexOption.IGNORE_CASE).find(html)?.groupValues?.get(1)
                ?.let { stripRanobesSuffix(it) }
            val titleTagRaw = Regex("""<title>(.*?)</title>""", RegexOption.IGNORE_CASE).find(html)?.groupValues?.get(1)
                ?.let { stripRanobesSuffix(it) }.orEmpty()

            val bulletSource = ogTitleRaw?.takeIf { it.isNotBlank() } ?: titleTagRaw
            val bulletSegments = bulletSource.split("•").map { ParserUtils.cleanText(stripRanobesSuffix(it)) }.filter { it.isNotBlank() }

            val title = ParserUtils.cleanText(
                h1MainRaw?.takeIf { it.isNotBlank() }
                    ?: bulletSegments.firstOrNull()
                    ?: "Ranobes Novel"
            )

            val altTitles = mutableListOf<String>()
            fun addAlt(candidate: String) {
                val clean = ParserUtils.cleanText(stripRanobesSuffix(candidate.replace(Regex("""\((?:old|new)\)""", RegexOption.IGNORE_CASE), "")))
                if (clean.isNotBlank() && !clean.equals(title, ignoreCase = true) && altTitles.none { it.equals(clean, ignoreCase = true) }) {
                    altTitles.add(clean)
                }
            }

            for (seg in bulletSegments.drop(1)) {
                addAlt(seg)
            }
            if (titleTagRaw.isNotBlank()) {
                titleTagRaw.split("•").forEach { addAlt(it) }
            }
            val subtitleBlock = Regex("""<span class="subtitle">(.*?)</span>""", RegexOption.DOT_MATCHES_ALL).find(html)?.groupValues?.get(1)
            if (!subtitleBlock.isNullOrBlank()) {
                val withBreaks = subtitleBlock
                    .replace(Regex("""(?i)<(?:p|br|div)[^>]*>"""), "\n")
                    .replace(Regex("""(?i)</(?:p|div)>"""), "\n")
                val cleanedSubtitle = ParserUtils.cleanDescription(withBreaks)
                for (line in cleanedSubtitle.lines()) {
                    addAlt(line)
                }
            }

            // Full description (strip "Read more" / "Collapse" toggle link)
            val rawDescBlock = Regex("""<div class="moreless__full">(.*?)</div>""", RegexOption.DOT_MATCHES_ALL).find(html)?.groupValues?.get(1)
                ?: Regex("""<meta property="og:description" content="([^"]+)"""").find(html)?.groupValues?.get(1).orEmpty()
            val descWithoutToggle = rawDescBlock
                .replace(Regex("""<a[^>]*class=['"][^'"]*moreless__toggle[^'"]*['"][^>]*>[\s\S]*?</a>""", RegexOption.IGNORE_CASE), "")
                .replace(Regex("""(?i)\bCollapse\s*$"""), "")
            val cleanDesc = ParserUtils.cleanDescription(descWithoutToggle)

            // Cover
            val rawCover = Regex("""<meta property="og:image" content="([^"]+)"""").find(html)?.groupValues?.get(1)
                ?: Regex("""background-image:\s*url\(([^)]+)\);""").find(html)?.groupValues?.get(1)?.trim('\'', '"')
            val coverUrl = ParserUtils.upgradeCoverUrl(rawCover)

            // Author
            val authorMatch = Regex("""<li>Authors:\s*<span class="tag_list"><a[^>]*>([^<]+)</a>""").find(html)
                ?: Regex("""Authors:\s*<a[^>]*>([^<]+)</a>""").find(html)
            val author = ParserUtils.sanitizeAuthor(authorMatch?.groupValues?.get(1))

            // Chapters: prioritize "In original:" -> fallback to "Translated:" -> legacy selectors
            val chapters = Regex("""In original:\s*(?:<[^>]+>)*\s*(\d+)\+?\s*chapters?""", RegexOption.IGNORE_CASE)
                .find(html)?.groupValues?.get(1)?.toDoubleOrNull()
                ?: Regex("""Translated:\s*(?:<[^>]+>)*\s*(\d+)\+?\s*chapters?""", RegexOption.IGNORE_CASE)
                    .find(html)?.groupValues?.get(1)?.toDoubleOrNull()
                ?: Regex("""Available:\s*<span class="grey">(\d+)\s*chapters""", RegexOption.IGNORE_CASE)
                    .find(html)?.groupValues?.get(1)?.toDoubleOrNull()
                ?: Regex("""Total written:\s*<a[^>]*>(\d+)\+?\s*chapters""", RegexOption.IGNORE_CASE)
                    .find(html)?.groupValues?.get(1)?.toDoubleOrNull()
                ?: Regex("""<span itemprop="name">(\d+)\+?\s*chapters</span>""", RegexOption.IGNORE_CASE)
                    .find(html)?.groupValues?.get(1)?.toDoubleOrNull()

            // Year: prioritize "Year of publishing:"
            val year = Regex("""Year of publishing:\s*(?:<[^>]+>)*\s*(\d{4})""", RegexOption.IGNORE_CASE).find(html)?.groupValues?.get(1)?.toIntOrNull()
                ?: Regex("""/tags/year/(\d{4})/""", RegexOption.IGNORE_CASE).find(html)?.groupValues?.get(1)?.toIntOrNull()
                ?: Regex("""Ranobes\s*\((\d{4})\)""").find(html)?.groupValues?.get(1)?.toIntOrNull()
                ?: Regex("""/uploads/posts/(\d{4})-""").find(html)?.groupValues?.get(1)?.toIntOrNull()

            // Genres & Tags (/tags/genre/ and /tags/events/, moving genre terms found in events into genres)
            val genres = mutableListOf<String>()
            val tags = mutableListOf<String>()
            Regex("""<a[^>]*href="[^"]*/tags/genre/[^"]*"[^>]*>([^<]+)</a>""", RegexOption.IGNORE_CASE).findAll(html).forEach { gMatch ->
                val g = ParserUtils.cleanText(gMatch.groupValues[1])
                if (g.isNotBlank() && genres.none { it.equals(g, ignoreCase = true) }) {
                    genres.add(g)
                }
            }
            val knownGenreTerms = setOf(
                "action", "adventure", "comedy", "drama", "fantasy", "horror", "mystery",
                "psychological", "romance", "sci-fi", "scifi", "sci-fantasy", "science fiction",
                "slice of life", "supernatural", "thriller", "tragedy", "mecha", "seinen",
                "shounen", "shoujo", "josei", "martial arts", "historical", "harem", "ecchi",
                "sports", "school life", "litrpg", "xuanhuan", "xianxia", "wuxia", "isekai"
            )
            Regex("""<a[^>]*href="[^"]*/tags/events/[^"]*"[^>]*>([^<]+)</a>""", RegexOption.IGNORE_CASE).findAll(html).forEach { tMatch ->
                val item = ParserUtils.cleanText(tMatch.groupValues[1])
                if (item.isBlank()) return@forEach
                val lower = item.lowercase()
                if (genres.any { it.equals(item, ignoreCase = true) }) {
                    return@forEach
                }
                if (knownGenreTerms.contains(lower)) {
                    genres.add(item)
                } else if (tags.none { it.equals(item, ignoreCase = true) }) {
                    tags.add(item)
                }
            }
            if (tags.isEmpty()) {
                val kwMeta = Regex("""<meta\s+itemprop="keywords"\s+content="([^"]+)"""", RegexOption.IGNORE_CASE).find(html)?.groupValues?.get(1)
                kwMeta?.split(",")?.forEach { raw ->
                    val item = ParserUtils.cleanText(raw)
                    if (item.isBlank() || genres.any { it.equals(item, ignoreCase = true) }) return@forEach
                    if (knownGenreTerms.contains(item.lowercase())) {
                        genres.add(item)
                    } else if (tags.none { it.equals(item, ignoreCase = true) }) {
                        tags.add(item)
                    }
                }
            }

            Result.success(
                ParsedWorkMetadata(
                    title = title,
                    alternativeTitles = altTitles,
                    description = cleanDesc,
                    type = WorkType.BOOK,
                    year = year,
                    bookChapters = chapters,
                    author = author,
                    genres = ParserUtils.normalizeChips(genres),
                    tags = ParserUtils.normalizeChips(tags),
                    coverUrl = coverUrl,
                    link = targetUrl,
                    source = MediaSource.RANOBES
                )
            )
        } catch (e: Exception) {
            Result.failure(e)
        }
    }



    private suspend fun fetchHtml(pathOrUrl: String): String? {
        val cleanPath = if (pathOrUrl.startsWith("http")) {
            val uri = try { URL(pathOrUrl) } catch (_: Exception) { null }
            uri?.file ?: pathOrUrl
        } else if (!pathOrUrl.startsWith("/")) "/$pathOrUrl" else pathOrUrl

        val mirrors = ParserDomainManager.getMirrors(ParserDomainManager.SOURCE_RANOBES)
        for (mirror in mirrors) {
            val fullUrl = if (cleanPath.startsWith("http")) cleanPath else "$mirror$cleanPath"
            val html = CloudflareBypasser.fetchHtmlWithFallback(fullUrl, referer = "$mirror/", timeoutMs = 8000L)
            if (html != null) {
                if (!cleanPath.startsWith("http")) {
                    ParserDomainManager.reportWorking(ParserDomainManager.SOURCE_RANOBES, mirror)
                }
                return html
            } else if (!cleanPath.startsWith("http")) {
                ParserDomainManager.reportFailure(ParserDomainManager.SOURCE_RANOBES, mirror)
            }
        }
        return null
    }
}
