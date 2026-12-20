package com.rn.library.parser

import com.rn.library.data.AnimeSeason
import com.rn.library.data.MangaType
import com.rn.library.data.WorkType
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder

object ShikimoriClient {
    fun getBaseUrl(): String = ParserDomainManager.getDomain(ParserDomainManager.SOURCE_SHIKIMORI)
    private const val USER_AGENT = "MyLibraryApp/4.0 (Android; github.com/RealNeal/MyLib)"
    private fun JSONObject.stringOrEmpty(key: String): String =
        if (isNull(key)) "" else optString(key)

    fun isShikimoriUrl(input: String): Boolean {
        val trimmed = input.trim().lowercase()
        return Regex("""shikimori\.[a-z]+""").containsMatchIn(trimmed)
    }

    fun parseShikimoriUrl(input: String): Pair<String, Long>? {
        val trimmed = input.trim()
        val regex = Regex("""shikimori\.[a-z]+\/(animes|mangas|ranobe)\/(?:z)?(\d+)""", RegexOption.IGNORE_CASE)
        val match = regex.find(trimmed) ?: return null
        val endpoint = match.groupValues[1].lowercase()
        val id = match.groupValues[2].toLongOrNull() ?: return null
        return Pair(endpoint, id)
    }

    // /api/doc/2.0.html recommends GraphQL. REST v2 has no catalogue routes.
    private val requestGate = Mutex()
    private var nextRequest = 0L
    private suspend fun request(path: String, body: String? = null): String? {
        requestGate.withLock {
            // 90 requests/minute, also below the 5 requests/second burst limit.
            delay((nextRequest - android.os.SystemClock.elapsedRealtime()).coerceAtLeast(0L))
            nextRequest = android.os.SystemClock.elapsedRealtime() + 670L
        }
        return withTimeoutOrNull(4000L) {
            CatalogHttp.fetch(getBaseUrl() + path, USER_AGENT, jsonBody = body)
        }
    }

    private suspend fun graph(query: String, variables: JSONObject = JSONObject()): JSONObject? {
        val body = JSONObject().put("query", query).put("variables", variables).toString()
        val response = request("/api/graphql", body) ?: return null
        return runCatching { JSONObject(response).optJSONObject("data") }.getOrNull()
    }

    private fun searchField(endpoint: String): String {
        val field = if (endpoint == "ranobe") "ranobe: mangas" else endpoint
        val kind = when (endpoint) {
            "ranobe" -> ", kind: \"light_novel,novel\""
            "mangas" -> ", kind: \"!light_novel,!novel\""
            else -> ""
        }
        val count = if (endpoint == "animes") "episodes" else "chapters volumes"
        return "$field(search: \$q, limit: 25$kind) { id name russian kind url $count " +
            "airedOn { year } poster { mainUrl originalUrl } }"
    }

    suspend fun search(
        query: String,
        filter: ShikimoriFilterType = ShikimoriFilterType.ALL
    ): Result<List<ShikimoriSearchResult>> = withContext(Dispatchers.IO) {
        try {
            val term = query.trim()
            if (term.isEmpty()) return@withContext Result.success(emptyList())
            val sections = when (filter) {
                ShikimoriFilterType.ANIME -> listOf("animes")
                ShikimoriFilterType.MANGA -> listOf("mangas")
                ShikimoriFilterType.RANOBE -> listOf("ranobe")
                ShikimoriFilterType.ALL -> listOf("animes", "mangas", "ranobe")
            }
            val fields = sections.joinToString(" ") { searchField(it) }
            val data = graph("query Catalog(\$q: String!) { $fields }", JSONObject().put("q", term))
            val encoded = URLEncoder.encode(term, "UTF-8")
            val groups = sections.map { section ->
                async {
                    val items = data?.optJSONArray(section)
                    val rows = items ?: fetchJsonArray("/api/$section?limit=25&search=$encoded")
                        ?: return@async null
                    (0 until rows.length()).mapNotNull { i ->
                        val row = rows.optJSONObject(i) ?: return@mapNotNull null
                        if (row.optLong("id") <= 0L) return@mapNotNull null
                        val item = parseSearchResultItem(if (items == null) row else graphQlAsRest(row), section)
                        item.takeUnless { section == "mangas" && it.targetType == WorkType.BOOK }
                    }
                }
            }.awaitAll().filterNotNull()
            check(groups.isNotEmpty()) { "Не удалось подключиться к Shikimori" }
            Result.success(groups.flatten().distinctBy { it.endpoint to it.id })
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    suspend fun fetchDetails(endpoint: String, id: Long): Result<ParsedWorkMetadata> = withContext(Dispatchers.IO) {
        try {
            require(endpoint in setOf("animes", "mangas", "ranobe") && id > 0)
            val field = if (endpoint == "animes") "animes" else "mangas"
            val count = if (field == "animes") "episodes studios { name }" else "chapters volumes"
            val query = "{ $field(ids: \"$id\", limit: 1) { id name russian english japanese synonyms kind url " +
                "$count descriptionHtml airedOn { year month date } poster { originalUrl mainUrl } " +
                "genres { name russian } personRoles { rolesEn person { name russian } } } }"
            val row = graph(query)?.optJSONArray(field)?.optJSONObject(0)?.takeIf { it.optLong("id") == id }
            val details = row?.let(::graphQlAsRest) ?: fetchJson("/api/$endpoint/$id")
                ?: error("Не удалось загрузить карточку Shikimori")
            val roles = if (row != null) row.optJSONArray("personRoles") else fetchJsonArray("/api/$endpoint/$id/roles")
            Result.success(parseMetadata(details, roles, endpoint))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    private fun graphQlAsRest(item: JSONObject): JSONObject = JSONObject(item.toString()).apply {
        // GraphQL returns these titles as strings; REST returns arrays.
        for (field in listOf("english", "japanese")) {
            if (!item.isNull(field) && item.opt(field) is String) {
                put(field, JSONArray().put(item.getString(field)))
            }
        }
        val aired = item.optJSONObject("airedOn")
        put("aired_on", aired?.stringOrEmpty("date")?.takeIf { it.isNotBlank() && it != "null" }
            ?: aired?.optInt("year")?.takeIf { it > 0 }?.toString().orEmpty())
        put("description", item.stringOrEmpty("descriptionHtml"))
        put("image", JSONObject().put("original", item.optJSONObject("poster")?.stringOrEmpty("originalUrl").orEmpty()
            .ifBlank { item.optJSONObject("poster")?.stringOrEmpty("mainUrl").orEmpty() }))
    }

    private fun parseSearchResultItem(obj: JSONObject, defaultEndpoint: String): ShikimoriSearchResult {
        val id = obj.getLong("id")
        val name = obj.stringOrEmpty("name")
        val russian = obj.stringOrEmpty("russian").ifBlank { name }
        val kind = obj.stringOrEmpty("kind")
        val imageObj = obj.optJSONObject("image")
        val imagePath = imageObj?.stringOrEmpty("original")?.takeIf { it.isNotBlank() }
            ?: imageObj?.stringOrEmpty("preview")
            ?: imageObj?.stringOrEmpty("x96")
        val coverUrl = imagePath?.takeIf { it.isNotBlank() }?.let {
            if (it.startsWith("http")) it else "${getBaseUrl()}$it"
        }
        val episodes = obj.optInt("episodes").takeIf { it > 0 }
        val chapters = obj.optInt("chapters").takeIf { it > 0 }
        val volumes = obj.optInt("volumes").takeIf { it > 0 }
        val airedOn = obj.stringOrEmpty("aired_on")
        val year = airedOn.take(4).toIntOrNull()
        val url = obj.stringOrEmpty("url")

        val targetType = when {
            defaultEndpoint == "animes" -> WorkType.ANIME
            kind == "light_novel" || kind == "novel" || defaultEndpoint == "ranobe" -> WorkType.BOOK
            else -> WorkType.MANGA
        }

        return ShikimoriSearchResult(
            id = id,
            name = name,
            russian = russian,
            kind = kind,
            year = year,
            coverUrl = coverUrl,
            episodes = episodes,
            chapters = chapters,
            volumes = volumes,
            targetType = targetType,
            endpoint = defaultEndpoint,
            url = url
        )
    }

    private fun parseMetadata(
        json: JSONObject,
        rolesArray: JSONArray?,
        endpoint: String
    ): ParsedWorkMetadata {
        val name = json.stringOrEmpty("name")
        val russian = json.stringOrEmpty("russian").ifBlank { name }
        val title = russian.ifBlank { name }

        // Alternative titles: name, english array, japanese array, synonyms array
        val altTitles = mutableListOf<String>()
        if (name.isNotBlank() && name != title) {
            altTitles.add(name)
        }
        json.optJSONArray("english")?.let { arr ->
            for (i in 0 until arr.length()) {
                val s = arr.optString(i)
                if (s.isNotBlank() && s != title && !altTitles.contains(s)) altTitles.add(s)
            }
        }
        json.optJSONArray("japanese")?.let { arr ->
            for (i in 0 until arr.length()) {
                val s = arr.optString(i)
                if (s.isNotBlank() && s != title && !altTitles.contains(s)) altTitles.add(s)
            }
        }
        json.optJSONArray("synonyms")?.let { arr ->
            for (i in 0 until arr.length()) {
                val s = arr.optString(i)
                if (s.isNotBlank() && s != title && !altTitles.contains(s)) altTitles.add(s)
            }
        }

        val kind = json.stringOrEmpty("kind").lowercase()
        val isRanobe = kind == "light_novel" || kind == "novel" || endpoint == "ranobe"
        val isAnime = endpoint == "animes"

        val workType = when {
            isAnime -> WorkType.ANIME
            isRanobe -> WorkType.BOOK
            else -> WorkType.MANGA
        }

        val mangaType = when (kind) {
            "manga", "one_shot", "doujin" -> MangaType.MANGA
            "manhwa" -> MangaType.MANHWA
            "manhua" -> MangaType.MANHUA
            else -> if (!isAnime && !isRanobe) MangaType.MANGA else null
        }

        val airedOn = json.stringOrEmpty("aired_on")
        val year = airedOn.take(4).toIntOrNull()
        val animeSeason = if (isAnime) parseSeason(airedOn) else null

        // Episodes / Chapters / Volumes
        val rawEpisodes = json.optInt("episodes").takeIf { it > 0 }?.toDouble()
        val rawChapters = json.optInt("chapters").takeIf { it > 0 }?.toDouble()
        val rawVolumes = json.optInt("volumes").takeIf { it > 0 }?.toDouble()

        val episodes = if (isAnime) rawEpisodes else null
        val chapters = if (workType == WorkType.MANGA) rawChapters else null
        val volumes = if (workType == WorkType.MANGA) rawVolumes else null
        val bookChapters = if (workType == WorkType.BOOK) rawChapters else null
        val bookVolumes = if (workType == WorkType.BOOK) rawVolumes else null

        // Description
        val rawDescription = json.stringOrEmpty("description")
        val description = cleanShikimoriText(rawDescription)

        // Cover
        val imageObj = json.optJSONObject("image")
        val imagePath = imageObj?.stringOrEmpty("original")?.takeIf { it.isNotBlank() }
            ?: imageObj?.stringOrEmpty("preview")
        val coverUrl = imagePath?.takeIf { it.isNotBlank() }?.let {
            if (it.startsWith("http")) it else "${getBaseUrl()}$it"
        }
        // Genres
        val genres = mutableListOf<String>()
        json.optJSONArray("genres")?.let { arr ->
            for (i in 0 until arr.length()) {
                val g = arr.optJSONObject(i) ?: continue
                val gRu = g.stringOrEmpty("russian").ifBlank { g.stringOrEmpty("name") }
                if (gRu.isNotBlank()) {
                    val formatted = gRu.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
                    if (!genres.contains(formatted)) genres.add(formatted)
                }
            }
        }

        // Author / Studio
        var author: String? = null
        if (rolesArray != null) {
            val authorCandidates = mutableListOf<String>()
            for (i in 0 until rolesArray.length()) {
                val roleItem = rolesArray.optJSONObject(i) ?: continue
                val person = roleItem.optJSONObject("person") ?: continue
                val roles = roleItem.optJSONArray("rolesEn") ?: roleItem.optJSONArray("roles")
                val isTargetRole = if (roles != null) {
                    var match = false
                    for (r in 0 until roles.length()) {
                        val roleStr = roles.optString(r).lowercase()
                        if (isAnime) {
                            if (roleStr.contains("original") || roleStr.contains("director") || roleStr.contains("creator")) match = true
                        } else {
                            if (roleStr.contains("story") || roleStr.contains("art") || roleStr.contains("author") || roleStr.contains("creator")) match = true
                        }
                    }
                    match
                } else false

                if (isTargetRole) {
                    val pName = person.stringOrEmpty("russian").ifBlank { person.stringOrEmpty("name") }
                    if (pName.isNotBlank() && !authorCandidates.contains(pName)) {
                        authorCandidates.add(pName)
                    }
                }
            }
            if (authorCandidates.isNotEmpty()) {
                author = authorCandidates.take(2).joinToString(", ")
            }
        }

        // Fallback for anime studio
        if (author.isNullOrBlank() && isAnime) {
            json.optJSONArray("studios")?.let { arr ->
                val studioList = mutableListOf<String>()
                for (i in 0 until arr.length()) {
                    val s = arr.optJSONObject(i)?.stringOrEmpty("name")
                    if (!s.isNullOrBlank()) studioList.add(s)
                }
                if (studioList.isNotEmpty()) {
                    author = studioList.joinToString(", ")
                }
            }
        }

        // Link
        val urlPath = json.stringOrEmpty("url")
        val link = if (urlPath.isNotBlank()) {
            if (urlPath.startsWith("http")) urlPath else "${getBaseUrl()}$urlPath"
        } else null

        return ParsedWorkMetadata(
            title = title,
            alternativeTitles = altTitles.take(5),
            description = description,
            type = workType,
            mangaType = mangaType,
            animeSeason = animeSeason,
            year = year,
            episodes = episodes,
            chapters = chapters ?: bookVolumes, // For books, volume count is stored in chapters
            volumes = volumes,
            bookChapters = bookChapters,
            coverUrl = coverUrl,
            author = author,
            genres = ParserUtils.normalizeChips(genres),
            link = link
        )
    }

    private fun parseSeason(airedOn: String?): AnimeSeason? {
        if (airedOn.isNullOrBlank()) return null
        val parts = airedOn.split("-")
        if (parts.size >= 2) {
            val month = parts[1].toIntOrNull() ?: return null
            return when (month) {
                12, 1, 2 -> AnimeSeason.WINTER
                3, 4, 5 -> AnimeSeason.SPRING
                6, 7, 8 -> AnimeSeason.SUMMER
                9, 10, 11 -> AnimeSeason.FALL
                else -> null
            }
        }
        return null
    }

    fun cleanShikimoriText(raw: String): String {
        if (raw.isBlank()) return ""
        var text = raw

        // Unescape common HTML entities
        text = text.replace("&quot;", "\"")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&#39;", "'")
            .replace("&nbsp;", " ")

        // [tag=value]content[/tag] -> content
        text = text.replace(
            Regex("""\[(?:character|anime|manga|ranobe|person|entry|url)=[^\]]*\](.*?)\[/(?:character|anime|manga|ranobe|person|entry|url)\]""", RegexOption.DOT_MATCHES_ALL)
        ) { it.groupValues[1] }

        // [spoiler=title]content[/spoiler] or [spoiler]content[/spoiler] -> content
        text = text.replace(
            Regex("""\[spoiler(?:=[^\]]*)?\](.*?)\[/spoiler\]""", RegexOption.DOT_MATCHES_ALL)
        ) { it.groupValues[1] }

        // [[keyword]] -> keyword
        text = text.replace(Regex("""\[\[(.*?)\]\]""")) { it.groupValues[1] }

        // Strip remaining BBCode tags like [b], [/b], [i], [/i]
        text = text.replace(Regex("""\[/?[a-zA-Z0-9_-]+(?:=[^\]]*)?\]"""), "")

        return ParserUtils.cleanDescription(text)
    }

    private suspend fun fetchJson(path: String): JSONObject? = fetchRest(path) { JSONObject(it) }

    private suspend fun fetchJsonArray(path: String): JSONArray? = fetchRest(path) { JSONArray(it) }

    private suspend fun <T> fetchRest(path: String, parse: (String) -> T): T? {
        val response = request(path) ?: return null
        return runCatching { parse(response) }.getOrNull()
    }
}
