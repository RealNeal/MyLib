package com.rn.library.parser

import com.rn.library.data.AnimeSeason
import com.rn.library.data.MangaType
import com.rn.library.data.WorkType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.URLEncoder
import org.jsoup.Jsoup

/**
 * Search and details fetched directly from myanimelist.net.
 */
object JikanClient {
    private const val BASE_URL = "https://myanimelist.net"
    private const val USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    fun isMalUrl(url: String): Boolean {
        return url.contains("myanimelist.net/anime/", ignoreCase = true) ||
                url.contains("myanimelist.net/manga/", ignoreCase = true)
    }

    fun parseMalUrl(url: String): Pair<String, Long>? {
        val regex = Regex("""myanimelist\.net/(anime|manga)/(\d+)""", RegexOption.IGNORE_CASE)
        val match = regex.find(url.trim()) ?: return null
        val type = match.groupValues[1].lowercase()
        val id = match.groupValues[2].toLongOrNull() ?: return null
        return Pair(type, id)
    }

    suspend fun search(
        query: String,
        filter: ShikimoriFilterType = ShikimoriFilterType.ALL
    ): Result<List<ShikimoriSearchResult>> = withContext(Dispatchers.IO) {
        try {
            val trimmed = query.trim()
            if (trimmed.isBlank()) return@withContext Result.success(emptyList())

            val encoded = URLEncoder.encode(trimmed, "UTF-8")
            val malType = when (filter) {
                ShikimoriFilterType.ANIME -> "anime"
                ShikimoriFilterType.MANGA, ShikimoriFilterType.RANOBE -> "manga"
                ShikimoriFilterType.ALL -> "all"
            }

            val prefixUrl = "$BASE_URL/search/prefix.json?type=$malType&keyword=$encoded&v=1"
            val json = fetchJson(prefixUrl)
            val results = mutableListOf<ShikimoriSearchResult>()

            val categories = json?.optJSONArray("categories")
            if (categories != null) {
                for (c in 0 until categories.length()) {
                    val cat = categories.optJSONObject(c) ?: continue
                    val catType = cat.optString("type").lowercase()
                    if (catType != "anime" && catType != "manga") continue
                    if (filter == ShikimoriFilterType.ANIME && catType != "anime") continue
                    if ((filter == ShikimoriFilterType.MANGA || filter == ShikimoriFilterType.RANOBE) && catType != "manga") continue

                    val items = cat.optJSONArray("items") ?: continue
                    for (i in 0 until items.length()) {
                        val item = items.optJSONObject(i) ?: continue
                        val id = item.optLong("id", 0L)
                        if (id <= 0L) continue

                        val payload = item.optJSONObject("payload")
                        val mediaType = payload?.optString("media_type").orEmpty()
                        val mediaLower = mediaType.lowercase()
                        val isNovel = mediaLower.contains("novel")

                        if (filter == ShikimoriFilterType.RANOBE && !isNovel) continue
                        if (filter == ShikimoriFilterType.MANGA && isNovel) continue

                        val targetType = when {
                            catType == "anime" -> WorkType.ANIME
                            isNovel -> WorkType.BOOK
                            else -> WorkType.MANGA
                        }

                        val title = ParserUtils.cleanText(item.optString("name"))
                        if (title.isBlank()) continue

                        val url = item.optString("url")
                            .takeIf { it.isNotBlank() }
                            ?: "$BASE_URL/$catType/$id"
                        val rawImage = item.optString("image_url").takeIf { it.isNotBlank() }
                        val coverUrl = cleanMalSearchCover(rawImage)
                        val year = payload?.optInt("start_year", 0)?.takeIf { it > 1900 }

                        results.add(
                            ShikimoriSearchResult(
                                id = id,
                                name = title,
                                russian = mediaType.ifBlank { catType.uppercase() },
                                kind = mediaLower.ifBlank { catType },
                                year = year,
                                coverUrl = coverUrl,
                                targetType = targetType,
                                endpoint = catType,
                                url = url,
                                source = MediaSource.MYANIMELIST
                            )
                        )
                    }
                }
            }

            var receivedResponse = categories != null
            if (results.isEmpty()) {
                val htmlEndpoints = when (filter) {
                    ShikimoriFilterType.ANIME -> listOf("anime")
                    ShikimoriFilterType.MANGA, ShikimoriFilterType.RANOBE -> listOf("manga")
                    else -> listOf("anime", "manga")
                }
                for (ep in htmlEndpoints) {
                    val searchPageUrl = "$BASE_URL/$ep.php?q=$encoded"
                    val html = fetchHtml(searchPageUrl) ?: continue
                    if (Jsoup.parse(html).selectFirst("input[name=q]") != null) receivedResponse = true
                    results.addAll(parseMalSearchHtml(html, ep).filter {
                        when (filter) {
                            ShikimoriFilterType.MANGA -> it.targetType == WorkType.MANGA
                            ShikimoriFilterType.RANOBE -> it.targetType == WorkType.BOOK
                            else -> true
                        }
                    })
                }
            }

            if (!receivedResponse && results.isEmpty()) {
                return@withContext Result.failure(IllegalStateException("Не удалось подключиться к MyAnimeList"))
            }
            Result.success(results.distinctBy { "${it.endpoint}:${it.id}" })
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun fetchDetails(endpoint: String, id: Long): Result<ParsedWorkMetadata> = withContext(Dispatchers.IO) {
        try {
            val normalizedEndpoint = if (endpoint.equals("manga", ignoreCase = true)) "manga" else "anime"
            val url = "$BASE_URL/$normalizedEndpoint/$id"
            val html = fetchHtml(url)
            if (html != null && Jsoup.parse(html).selectFirst("[itemprop=name], h1.title-name") != null) {
                return@withContext Result.success(parseMalDetailsHtml(normalizedEndpoint, id, html, url))
            }
            Result.failure(Exception("Не удалось загрузить страницу MyAnimeList"))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    internal fun parseMalDetailsHtml(
        endpoint: String,
        id: Long,
        html: String,
        url: String = "$BASE_URL/$endpoint/$id"
    ): ParsedWorkMetadata {
        val isAnime = endpoint.equals("anime", ignoreCase = true)

        val h1Title = if (isAnime) {
            Regex("""<h1[^>]*class="[^"]*title-name[^"]*"[^>]*>([\s\S]*?)</h1>""", RegexOption.IGNORE_CASE)
                .find(html)?.groupValues?.get(1)
        } else {
            Regex("""<span[^>]*class="[^"]*h1-title[^"]*"[^>]*><span[^>]*itemprop="name"[^>]*>([\s\S]*?)(?:<br\s*/?>|<span[^>]*class="[^"]*title-english|</span>)""", RegexOption.IGNORE_CASE)
                .find(html)?.groupValues?.get(1)
                ?: Regex("""<span[^>]*itemprop="name"[^>]*>([^<]+)""", RegexOption.IGNORE_CASE)
                    .find(html)?.groupValues?.get(1)
        }

        val ogTitle = Regex("""<meta[^>]*property="og:title"[^>]*content="([^"]+)"""", RegexOption.IGNORE_CASE)
            .find(html)?.groupValues?.get(1)
            ?.replace(Regex("""\s*-\s*MyAnimeList\.net$""", RegexOption.IGNORE_CASE), "")

        val mainTitle = ParserUtils.cleanText(
            stripHtmlTags(h1Title.orEmpty()).ifBlank { ogTitle.orEmpty() }
        ).ifBlank { "MyAnimeList #$id" }

        val altTitles = mutableListOf<String>()
        fun addAlt(candidate: String?) {
            val clean = ParserUtils.cleanText(candidate.orEmpty())
            if (clean.isNotBlank() && !clean.equals(mainTitle, ignoreCase = true) && !altTitles.contains(clean)) {
                altTitles.add(clean)
            }
        }

        val subEnglish = if (isAnime) {
            Regex("""<p[^>]*class="[^"]*title-english[^"]*"[^>]*>([\s\S]*?)</p>""", RegexOption.IGNORE_CASE)
                .find(html)?.groupValues?.get(1)
        } else {
            Regex("""<span[^>]*class="[^"]*title-english[^"]*"[^>]*>([\s\S]*?)</span>""", RegexOption.IGNORE_CASE)
                .find(html)?.groupValues?.get(1)
        }
        addAlt(stripHtmlTags(subEnglish.orEmpty()))

        var mediaTypeRaw = ""
        var year: Int? = null
        var animeSeason: AnimeSeason? = null
        var episodes: Double? = null
        var chapters: Double? = null
        var volumes: Double? = null
        val authorsList = mutableListOf<String>()
        val genresList = mutableListOf<String>()
        val tagsList = mutableListOf<String>()

        val blockRegex = Regex("""<div[^>]*class="[^"]*spaceit_pad[^"]*"[^>]*>([\s\S]*?)</div>""", RegexOption.IGNORE_CASE)
        val labelRegex = Regex("""<span[^>]*class="dark_text"[^>]*>([^<]+)</span>""", RegexOption.IGNORE_CASE)
        val linkRegex = Regex("""<a[^>]*>([\s\S]*?)</a>""", RegexOption.IGNORE_CASE)

        for (match in blockRegex.findAll(html)) {
            val block = match.groupValues[1]
            val label = ParserUtils.cleanText(labelRegex.find(block)?.groupValues?.get(1).orEmpty())
                .trimEnd(':').lowercase()
            if (label.isBlank()) continue

            val withoutLabel = block.replaceFirst(labelRegex, "")
            val plainValue = ParserUtils.cleanText(stripHtmlTags(withoutLabel))
            val linkValues = linkRegex.findAll(withoutLabel)
                .map { ParserUtils.cleanText(stripHtmlTags(it.groupValues[1])) }
                .filter { it.isNotBlank() }
                .distinct()
                .toList()

            when (label) {
                "english", "japanese" -> addAlt(plainValue)
                "synonyms" -> plainValue.split(',').forEach { addAlt(it) }
                "type" -> mediaTypeRaw = linkValues.firstOrNull() ?: plainValue
                "episodes" -> episodes = Regex("""^(\d+)""").find(plainValue)?.groupValues?.get(1)?.toDoubleOrNull()
                "volumes" -> volumes = Regex("""^(\d+)""").find(plainValue)?.groupValues?.get(1)?.toDoubleOrNull()
                "chapters" -> chapters = Regex("""^(\d+)""").find(plainValue)?.groupValues?.get(1)?.toDoubleOrNull()
                "aired", "published" -> {
                    if (year == null) {
                        year = Regex("""\b(19\d{2}|20\d{2})\b""").find(plainValue)?.groupValues?.get(1)?.toIntOrNull()
                    }
                }
                "premiered" -> {
                    val text = (linkValues.firstOrNull() ?: plainValue).lowercase()
                    if (year == null) {
                        year = Regex("""\b(19\d{2}|20\d{2})\b""").find(text)?.groupValues?.get(1)?.toIntOrNull()
                    }
                    animeSeason = when {
                        text.contains("winter") -> AnimeSeason.WINTER
                        text.contains("spring") -> AnimeSeason.SPRING
                        text.contains("summer") -> AnimeSeason.SUMMER
                        text.contains("fall") || text.contains("autumn") -> AnimeSeason.FALL
                        else -> animeSeason
                    }
                }
                "studios" -> {
                    if (isAnime && authorsList.isEmpty()) {
                        linkValues.filter { !it.equals("None found", ignoreCase = true) && !it.startsWith("add ", ignoreCase = true) }
                            .forEach { if (!authorsList.contains(it)) authorsList.add(it) }
                    }
                }
                "authors" -> {
                    if (!isAnime) {
                        val names = if (linkValues.isNotEmpty()) linkValues else listOf(plainValue)
                        names.forEach { rawName ->
                            val cleanName = formatMalPersonName(rawName)
                            if (cleanName.isNotBlank() && !authorsList.contains(cleanName)) {
                                authorsList.add(cleanName)
                            }
                        }
                    }
                }
                "genres", "genre", "explicit genres", "explicit genre", "demographic" -> {
                    linkValues.forEach { g ->
                        if (!genresList.contains(g)) genresList.add(g)
                    }
                }
                "themes", "theme" -> {
                    linkValues.forEach { t ->
                        if (!tagsList.contains(t)) tagsList.add(t)
                    }
                }
            }
        }

        val ogImage = Regex("""<meta[^>]*property="og:image"[^>]*content="([^"]+)"""", RegexOption.IGNORE_CASE)
            .find(html)?.groupValues?.get(1)
        val coverUrl = upgradeMalCover(ogImage)

        val rawDescHtml = if (isAnime) {
            Regex("""<p[^>]*itemprop="description"[^>]*>([\s\S]*?)</p>""", RegexOption.IGNORE_CASE)
                .find(html)?.groupValues?.get(1)
        } else {
            Regex("""<span[^>]*itemprop="description"[^>]*>([\s\S]*?)</span>""", RegexOption.IGNORE_CASE)
                .find(html)?.groupValues?.get(1)
        }
        val cleanedRawDesc = rawDescHtml
            ?.replace(Regex("""\(\s*Source:[^)]+\)""", RegexOption.IGNORE_CASE), "")
            ?.replace(Regex("""\[\s*Written by MAL Rewrite\s*\]""", RegexOption.IGNORE_CASE), "")
        val cleanDesc = ParserUtils.cleanDescription(cleanedRawDesc.orEmpty())

        val kindLower = mediaTypeRaw.lowercase()
        val isNovel = !isAnime && kindLower.contains("novel")
        val targetType = when {
            isAnime -> WorkType.ANIME
            isNovel -> WorkType.BOOK
            else -> WorkType.MANGA
        }
        val mangaType = when {
            kindLower == "manhwa" -> MangaType.MANHWA
            kindLower == "manhua" -> MangaType.MANHUA
            targetType == WorkType.MANGA -> MangaType.MANGA
            else -> null
        }

        val authorStr = ParserUtils.sanitizeAuthor(authorsList.joinToString(", "))

        return ParsedWorkMetadata(
            title = mainTitle,
            alternativeTitles = altTitles.distinct(),
            description = cleanDesc,
            type = targetType,
            mangaType = mangaType,
            animeSeason = if (targetType == WorkType.ANIME) animeSeason else null,
            year = year,
            episodes = if (targetType == WorkType.ANIME) episodes else null,
            chapters = when (targetType) {
                WorkType.MANGA -> chapters
                WorkType.BOOK -> volumes
                else -> null
            },
            volumes = if (targetType == WorkType.MANGA) volumes else null,
            bookChapters = if (targetType == WorkType.BOOK) chapters else null,
            coverUrl = coverUrl,
            author = authorStr,
            genres = ParserUtils.normalizeChips(genresList),
            tags = ParserUtils.normalizeChips(tagsList),
            link = "$BASE_URL/${if (isAnime) "anime" else "manga"}/$id",
            source = MediaSource.MYANIMELIST
        )
    }

    private fun parseMalSearchHtml(html: String, endpoint: String): List<ShikimoriSearchResult> {
        val document = Jsoup.parse(html, BASE_URL)
        return document.select("a.hoverinfo_trigger[href]").mapNotNull { link ->
            val url = link.absUrl("href")
            val (type, id) = parseMalUrl(url) ?: return@mapNotNull null
            if (type != endpoint) return@mapNotNull null
            val name = ParserUtils.cleanText(link.text())
            if (name.isBlank()) return@mapNotNull null
            val row = link.closest("tr")
            val mediaType = row?.children()?.getOrNull(2)?.text().orEmpty()
            val novel = mediaType.contains("novel", ignoreCase = true)
            val cover = row?.selectFirst("img")?.let { image ->
                image.attr("data-src").ifBlank { image.attr("src") }
            }
            ShikimoriSearchResult(
                id = id, name = name, russian = mediaType.ifBlank { endpoint.uppercase() },
                kind = mediaType.lowercase().ifBlank { endpoint }, year = null,
                coverUrl = cleanMalSearchCover(cover),
                targetType = when {
                    endpoint == "anime" -> WorkType.ANIME
                    novel -> WorkType.BOOK
                    else -> WorkType.MANGA
                },
                endpoint = endpoint, url = url, source = MediaSource.MYANIMELIST
            )
        }.distinctBy { it.id }.take(15)
    }

    private fun cleanMalSearchCover(raw: String?): String? {
        if (raw.isNullOrBlank() || raw.contains("questionmark", ignoreCase = true)) return null
        val cleaned = raw
            .replace(Regex("""/r/\d+x\d+"""), "")
            .substringBefore("?")
        return ParserUtils.upgradeCoverUrl(cleaned)
    }

    private fun upgradeMalCover(raw: String?): String? {
        if (raw.isNullOrBlank() || raw.contains("questionmark", ignoreCase = true)) return null
        val noQuery = raw.substringBefore("?").replace(Regex("""/r/\d+x\d+"""), "")
        val large = Regex("""^(https://cdn\.myanimelist\.net/images/(?:anime|manga)/\d+/\d+)(\.jpg)$""", RegexOption.IGNORE_CASE)
            .replace(noQuery) { "${it.groupValues[1]}l${it.groupValues[2]}" }
        return ParserUtils.upgradeCoverUrl(large)
    }

    private fun formatMalPersonName(raw: String): String {
        val cleaned = ParserUtils.cleanText(raw)
        if (!cleaned.contains(",")) return cleaned
        val parts = cleaned.split(",").map { it.trim() }.filter { it.isNotBlank() }
        return if (parts.size == 2) "${parts[1]} ${parts[0]}" else cleaned
    }

    private fun stripHtmlTags(raw: String): String {
        return raw.replace(Regex("""<[^>]+>"""), " ")
    }

    private suspend fun fetchJson(urlString: String): JSONObject? {
        val text = fetchText(urlString, "application/json, text/javascript, */*; q=0.01") ?: return null
        return try {
            JSONObject(text)
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun fetchHtml(urlString: String): String? {
        return fetchText(urlString, "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
    }

    private suspend fun fetchText(urlString: String, acceptHeader: String): String? =
        CatalogHttp.fetch(urlString, USER_AGENT, accept = acceptHeader, referer = "$BASE_URL/")
}
