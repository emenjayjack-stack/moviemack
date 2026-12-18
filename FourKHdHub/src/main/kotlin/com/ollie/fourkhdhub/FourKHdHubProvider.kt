package com.ollie.fourkhdhub

import com.lagradost.cloudstream3.Actor
import com.lagradost.cloudstream3.ActorData
import com.lagradost.cloudstream3.Episode
import com.lagradost.cloudstream3.HomePageResponse
import com.lagradost.cloudstream3.LoadResponse
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.MainPageRequest
import com.lagradost.cloudstream3.Score
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.SearchResponseList
import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.amap
import com.lagradost.cloudstream3.app
import com.lagradost.cloudstream3.base64Decode
import com.lagradost.cloudstream3.mainPageOf
import com.lagradost.cloudstream3.newEpisode
import com.lagradost.cloudstream3.newHomePageResponse
import com.lagradost.cloudstream3.newMovieLoadResponse
import com.lagradost.cloudstream3.newMovieSearchResponse
import com.lagradost.cloudstream3.newSearchResponseList
import com.lagradost.cloudstream3.newTvSeriesLoadResponse
import com.lagradost.cloudstream3.newTvSeriesSearchResponse
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.Qualities
import com.lagradost.cloudstream3.utils.getQualityFromName
import com.lagradost.cloudstream3.utils.newExtractorLink
import org.json.JSONObject
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.net.URI
import java.net.URLEncoder
import java.util.Locale

private const val BROWSER_UA =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

private val BROWSER_HEADERS = mapOf(
    "User-Agent" to BROWSER_UA,
    "Accept-Language" to "en-US,en;q=0.9",
    "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8"
)

private val STREAM_HEADERS = mapOf("User-Agent" to BROWSER_UA)

private val QUALITY_REGEX =
    Regex("""\b(2160p|1440p|1080p|720p|576p|480p|360p|240p|4k)\b""", RegexOption.IGNORE_CASE)

private val MEDIATOR_TOKEN_REGEX =
    Regex("""s\(\s*['"]o['"]\s*,\s*['"]([^'"]+)['"]""")

private val EPISODE_CODE_REGEX =
    Regex("""S(\d+)\s*E(\d+)""", RegexOption.IGNORE_CASE)

private val SEASON_REGEX =
    Regex("""S(\d+)""", RegexOption.IGNORE_CASE)

private val YEAR_REGEX = Regex("""\b(?:19|20)\d{2}\b""")

private val TITLE_YEAR_REGEX = Regex("""^(.*?)\s*\(((?:19|20)\d{2})\)\s*$""")

private data class LinkEntry(
    val quality: String,
    val tag: String,
    val server: String,
    val url: String
)

private data class StreamResult(
    val url: String,
    val name: String,
    val quality: Int,
    val referer: String
)

class FourKHdHubProvider : MainAPI() {
    override var name = "4KHDHub"
    override var mainUrl = "https://4khdhub.lol"
    override var lang = "en"

    override val hasMainPage = true
    override val hasQuickSearch = false
    override val supportedTypes = setOf(TvType.Movie, TvType.TvSeries)

    override val mainPage = mainPageOf(
        "home" to "Latest Releases",
        "category/movies" to "Latest Movies",
        "category/series" to "Latest Series",
        "category/hindi-movies" to "Hindi Movies",
        "category/hindi-series" to "Hindi Series",
        "category/netflix" to "Netflix",
        "category/anime" to "Anime"
    )

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse? {
        val doc = fetch4khdhub(buildListingUrl(request.data, page)) ?: return null
        val items = parseCards(doc)
        val hasNext = doc.selectFirst("a.pagination-next") != null
        return newHomePageResponse(request.name, items, hasNext)
    }

    override suspend fun search(query: String, page: Int): SearchResponseList? {
        val encoded = URLEncoder.encode(query, Charsets.UTF_8.name())
        val url = if (page <= 1) {
            "$mainUrl/?s=$encoded"
        } else {
            "$mainUrl/page/$page/?s=$encoded"
        }
        val doc = fetch4khdhub(url) ?: return null
        val items = parseCards(doc)
        val hasNext = doc.selectFirst("a.pagination-next") != null
        return newSearchResponseList(items, hasNext)
    }

    override suspend fun load(url: String): LoadResponse? {
        val pageUrl = absoluteUrl(url)
        val doc = fetch4khdhub(pageUrl) ?: return null

        val rawTitle = cleanText(doc.selectFirst("h1.page-title")?.text().orEmpty())
        if (rawTitle.isBlank()) return null

        val titleYear = TITLE_YEAR_REGEX.find(rawTitle)
        val displayName = titleYear?.groupValues?.get(1)?.trim()?.takeIf { it.isNotBlank() } ?: rawTitle
        val metadata = parseMetadata(doc)
        val year = titleYear?.groupValues?.get(2)?.toIntOrNull()
            ?: extractYear(metadata["Release"])
            ?: extractYear(metadata["Last Air"])

        val poster = doc.selectFirst(".poster-image img")
            ?.attr("src")
            ?.takeIf { it.isNotBlank() }
            ?.let { absoluteUrl(it) }
        val plot = doc.selectFirst("p.mt-4")?.text()?.trim()?.takeIf { it.isNotBlank() }
            ?: doc.selectFirst(".content-section p")?.text()?.trim()?.takeIf { it.isNotBlank() }
        val score = Score.from10(doc.selectFirst(".imdb-score")?.text()?.trim())
        val tags = doc.select(".badge-outline a")
            .map { cleanText(it.text()) }
            .filter { it.isNotEmpty() }
            .distinct()
            .takeIf { it.isNotEmpty() }
        val actors = parseActors(metadata["Stars"]).takeIf { it.isNotEmpty() }

        val isSeries = pageUrl.contains("-series-", ignoreCase = true) ||
            doc.selectFirst("#series-tabs") != null ||
            doc.selectFirst("#episodes .episode-item") != null ||
            metadata.containsKey("Seasons")

        return if (isSeries) {
            val episodes = parseEpisodes(doc, poster).ifEmpty { parseSeriesFallback(doc, poster) }
            newTvSeriesLoadResponse(displayName, pageUrl, TvType.TvSeries, episodes) {
                posterUrl = poster
                this.year = year
                this.plot = plot
                this.tags = tags
                this.score = score
                this.actors = actors
            }
        } else {
            val data = parseMovieEntries(doc).joinToString("\n")
            newMovieLoadResponse(displayName, pageUrl, TvType.Movie, dataUrl = data) {
                posterUrl = poster
                this.year = year
                this.plot = plot
                this.tags = tags
                this.score = score
                this.actors = actors
            }
        }
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val entries = decodeEntries(data).distinctBy { "${it.url}|${it.quality}|${it.tag}|${it.server}" }
        if (entries.isEmpty()) return false

        var emitted = false
        entries.chunked(3).forEach { chunk ->
            val resolved = chunk.amap { entry -> resolveEntry(entry) }
            resolved.flatten().distinctBy { it.url }.forEach { stream ->
                val link = newExtractorLink(
                    source = this.name,
                    name = stream.name,
                    url = stream.url,
                    type = ExtractorLinkType.VIDEO
                ) {
                    quality = stream.quality
                    referer = stream.referer
                    headers = STREAM_HEADERS
                }
                callback(link)
                emitted = true
            }
        }
        return emitted
    }

    private fun buildListingUrl(data: String, page: Int): String {
        val clean = data.trim().trim('/')
        val isHome = clean.isEmpty() || clean.equals("home", ignoreCase = true)
        return when {
            isHome && page <= 1 -> "$mainUrl/"
            isHome -> "$mainUrl/page/$page/"
            page <= 1 -> "$mainUrl/$clean/"
            else -> "$mainUrl/$clean/page/$page/"
        }
    }

    private suspend fun fetch4khdhub(url: String): Document? {
        return runCatching {
            app.get(
                url,
                headers = BROWSER_HEADERS,
                referer = "$mainUrl/",
                timeout = 25
            ).document
        }.getOrNull()
    }

    private fun parseCards(doc: Document): List<SearchResponse> {
        return doc.select("a.movie-card").mapNotNull { card ->
            val href = card.attr("href").trim()
            if (href.isBlank()) return@mapNotNull null

            val pageUrl = absoluteUrl(href)
            val rawTitle = cleanText(card.selectFirst(".movie-card-title")?.text().orEmpty())
            val title = rawTitle.ifBlank {
                card.attr("aria-label").removeSuffix(" details").trim()
            }
            if (title.isBlank()) return@mapNotNull null

            val meta = card.selectFirst(".movie-card-meta")?.text().orEmpty()
            val year = extractYear(meta)
            val poster = card.selectFirst(".movie-card-image img")?.let { image ->
                val src = image.attr("src").trim()
                if (src.isBlank() || src.startsWith("data:", ignoreCase = true)) {
                    image.attr("data-src").trim()
                } else {
                    src
                }
            }?.takeIf { it.isNotBlank() }?.let { absoluteUrl(it) }

            val isSeries = href.contains("-series-", ignoreCase = true) ||
                SEASON_REGEX.containsMatchIn(meta)

            if (isSeries) {
                newTvSeriesSearchResponse(title, pageUrl, TvType.TvSeries, fix = false) {
                    posterUrl = poster
                    this.year = year
                }
            } else {
                newMovieSearchResponse(title, pageUrl, TvType.Movie, fix = false) {
                    posterUrl = poster
                    this.year = year
                }
            }
        }.distinctBy { it.url }
    }

    private fun parseMetadata(doc: Document): Map<String, String> {
        val result = linkedMapOf<String, String>()
        doc.select(".metadata-item").forEach { item ->
            val key = cleanText(item.selectFirst(".metadata-label")?.text().orEmpty()).trimEnd(':').trim()
            val value = cleanText(item.selectFirst(".metadata-value")?.text().orEmpty())
            if (key.isNotEmpty() && value.isNotEmpty()) result[key] = value
        }
        return result
    }

    private fun parseActors(stars: String?): List<ActorData> {
        if (stars.isNullOrBlank()) return emptyList()
        var names = Regex("""([^,()]+?)\s*\([^)]*\)""").findAll(stars)
            .mapNotNull { it.groupValues.getOrNull(1)?.trim()?.takeIf { name -> name.isNotEmpty() } }
            .toList()
        if (names.isEmpty()) {
            names = stars.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        }
        return names.distinct().map { ActorData(Actor(it)) }
    }

    private fun parseMovieEntries(doc: Document): List<String> {
        val out = mutableListOf<String>()
        val seen = mutableSetOf<String>()

        for (item in doc.select(".download-item")) {
            val headerElement = item.selectFirst(".download-header .flex-1")
            val headerTitle = cleanText(
                headerElement?.textNodes()?.joinToString(" ") { it.text() }.orEmpty()
            ).ifBlank {
                cleanText(item.selectFirst(".download-header")?.text().orEmpty())
            }
            val fileTitle = cleanText(item.selectFirst(".file-title")?.text().orEmpty())
            val tag = headerTitle.ifBlank { fileTitle }
            val quality = detectQuality(headerTitle, fileTitle, item.text())

            val anchors = item.select("a[href]").filter { isMediatorLink(it.attr("href")) }
            val preferred = anchors
                .filter { it.text().contains("hubcloud", ignoreCase = true) }
                .ifEmpty { anchors }

            for (anchor in preferred) {
                val href = absoluteUrl(anchor.attr("href"))
                if (!href.startsWith("http", ignoreCase = true)) continue
                val server = serverLabel(anchor.text())
                val key = "$href|$tag|$server"
                if (seen.add(key)) out.add(encodeEntry(quality, tag, server, href))
            }
        }
        return out
    }

    private fun parseEpisodes(doc: Document, poster: String?): List<Episode> {
        val merged = linkedMapOf<Pair<Int, Int>, Pair<MutableList<String>, MutableSet<String>>>()
        val groups = doc.select("#episodes .episode-item").ifEmpty { doc.select(".episode-item") }

        for (group in groups) {
            val seasonText = cleanText(group.selectFirst(".episode-number")?.text().orEmpty())
            val groupSeason = SEASON_REGEX.find(seasonText)?.groupValues?.get(1)?.toIntOrNull()
            val groupTitle = cleanText(group.selectFirst(".episode-title")?.text().orEmpty())

            for (item in group.select(".episode-download-item")) {
                val fileTitle = cleanText(item.selectFirst(".episode-file-title")?.text().orEmpty())
                val badgeText = cleanText(item.selectFirst(".badge-psa")?.text().orEmpty())

                val codeMatch = EPISODE_CODE_REGEX.find(fileTitle)
                val season = codeMatch?.groupValues?.get(1)?.toIntOrNull()
                    ?: groupSeason
                    ?: 1
                val episodeNumber = codeMatch?.groupValues?.get(2)?.toIntOrNull()
                    ?: Regex("""(\d+)""").find(badgeText)?.groupValues?.get(1)?.toIntOrNull()
                    ?: continue
                if (season <= 0 || episodeNumber <= 0) continue

                val key = season to episodeNumber
                val bucket = merged.getOrPut(key) { mutableListOf<String>() to mutableSetOf<String>() }
                val tag = groupTitle.ifBlank { fileTitle }
                val quality = detectQuality(groupTitle, fileTitle)

                val anchors = item.select(".episode-links a[href]").filter { isMediatorLink(it.attr("href")) }
                val preferred = anchors
                    .filter { it.text().contains("hubcloud", ignoreCase = true) }
                    .ifEmpty { anchors }

                for (anchor in preferred) {
                    val href = absoluteUrl(anchor.attr("href"))
                    if (!href.startsWith("http", ignoreCase = true)) continue
                    val server = serverLabel(anchor.text())
                    if (bucket.second.add("$href|$server")) {
                        bucket.first.add(encodeEntry(quality, tag, server, href))
                    }
                }
            }
        }

        return merged.entries
            .sortedWith(compareBy({ it.key.first }, { it.key.second }))
            .map { (key, bucket) ->
                val entries = bucket.first
                newEpisode(
                    url = entries.joinToString("\n"),
                    fix = false,
                    initializer = {
                        name = String.format(Locale.US, "S%02dE%02d", key.first, key.second)
                        season = key.first
                        episode = key.second
                        posterUrl = poster
                    }
                )
            }
    }

    // Series with no per-episode rows only expose season packs; surface the pack links as one playable group.
    private fun parseSeriesFallback(doc: Document, poster: String?): List<Episode> {
        val entries = parseMovieEntries(doc)
        if (entries.isEmpty()) return emptyList()
        return listOf(
            newEpisode(
                url = entries.joinToString("\n"),
                fix = false,
                initializer = {
                    name = "Complete Pack"
                    season = 1
                    episode = 1
                    posterUrl = poster
                }
            )
        )
    }

    private suspend fun resolveEntry(entry: LinkEntry): List<StreamResult> {
        return runCatching {
            val mediatorResponse = app.get(
                entry.url,
                headers = BROWSER_HEADERS,
                referer = "$mainUrl/",
                timeout = 20
            )
            val token = MEDIATOR_TOKEN_REGEX.find(mediatorResponse.text)?.groupValues?.get(1)?.trim()
            if (token.isNullOrEmpty()) return@runCatching emptyList<StreamResult>()

            val target = decodeGreenmotorsToken(token)
            if (target.isNullOrBlank() || !target.startsWith("http", ignoreCase = true)) {
                return@runCatching emptyList<StreamResult>()
            }
            if (target.contains("hubdrive", ignoreCase = true)) {
                return@runCatching emptyList<StreamResult>()
            }
            resolveHubCloudTarget(target, entry)
        }.getOrElse { emptyList() }
    }

    private fun decodeGreenmotorsToken(token: String): String? {
        return runCatching {
            val first = decodeBase64Flexible(token)
            val second = decodeBase64Flexible(first)
            val rotated = rot13(second)
            val jsonText = decodeBase64Flexible(rotated)
            val json = JSONObject(jsonText)
            val encodedTarget = json.optString("o")
            if (encodedTarget.isBlank()) {
                null
            } else {
                decodeBase64Flexible(encodedTarget)
            }
        }.getOrNull()
    }

    private fun decodeBase64Flexible(value: String): String {
        val cleaned = value.trim()
            .replace(Regex("""\s+"""), "")
            .replace('-', '+')
            .replace('_', '/')
        val padded = cleaned + "=".repeat((4 - cleaned.length % 4) % 4)
        return base64Decode(padded)
    }

    private fun rot13(input: String): String = buildString(input.length) {
        for (c in input) {
            append(
                when (c) {
                    in 'a'..'z' -> 'a' + ((c - 'a' + 13) % 26)
                    in 'A'..'Z' -> 'A' + ((c - 'A' + 13) % 26)
                    else -> c
                }
            )
        }
    }

    private suspend fun resolveHubCloudTarget(target: String, entry: LinkEntry): List<StreamResult> {
        val targetDoc = fetchExternalDocument(target, "$mainUrl/", 20L)
            ?: return emptyList()

        val downloadHref = firstNonBlank(
            targetDoc.selectFirst("#download")?.attr("href"),
            targetDoc.selectFirst("a[href*='gamerxyt.com']")?.attr("href"),
            targetDoc.selectFirst("a[href*='hubcloud.php']")?.attr("href"),
            targetDoc.selectFirst("a.btn-primary[href]")?.attr("href")
        )
        val downloadUrl = when {
            !downloadHref.isNullOrBlank() -> resolveUrl(target, downloadHref)
            target.contains("hubcloud.php", ignoreCase = true) ||
                target.contains("gamerxyt.com", ignoreCase = true) -> target
            else -> null
        }
        if (downloadUrl.isNullOrBlank()) return emptyList()

        val downloadDoc = fetchExternalDocument(downloadUrl, target, 20L)
            ?: return emptyList()

        val qualityText = detectQuality(entry.quality, entry.tag).ifBlank {
            detectQuality(targetDoc.title(), downloadDoc.title(), downloadUrl)
        }
        val qualityInt = if (qualityText.isBlank()) {
            Qualities.Unknown.value
        } else {
            getQualityFromName(qualityText)
        }

        val anchors = (downloadDoc.select("div.card-body h2 a.btn[href]").toList() +
            downloadDoc.select("a.btn[href]").toList()).distinctBy { it.attr("href") }

        val results = mutableListOf<StreamResult>()
        for (anchor in anchors) {
            val href = anchor.attr("href").trim()
            if (href.isBlank() || !isDownloadAnchor(anchor, href)) continue
            val url = resolveUrl(downloadUrl, href)
            if (!url.startsWith("http", ignoreCase = true)) continue

            val label = downloadServerLabel(anchor.text(), url)
            val tagSuffix = entry.tag.takeIf { it.isNotBlank() }?.let { " - $it" }.orEmpty()
            results.add(
                StreamResult(
                    url = url,
                    name = "$label$tagSuffix".take(140),
                    quality = qualityInt,
                    referer = originOf(downloadUrl)
                )
            )
        }
        return results.distinctBy { it.url }
    }

    private suspend fun fetchExternalDocument(url: String, referer: String, timeoutSeconds: Long): Document? {
        return runCatching {
            app.get(
                url,
                headers = BROWSER_HEADERS,
                referer = referer,
                timeout = timeoutSeconds
            ).document
        }.getOrNull()
    }

    private fun isDownloadAnchor(anchor: Element, href: String): Boolean {
        val text = anchor.text().trim().lowercase(Locale.US)
        val classes = anchor.className().lowercase(Locale.US)
        val lowerHref = href.lowercase(Locale.US)

        val blockedText = listOf(
            "watch online", "login", "tutorial", "telegram", "copy", "share", "report",
            "vpn", "idm", "ida", "how ?", "click here", "browser", "dns"
        ).any { text.contains(it) }
        val blockedUrl = listOf(
            "play4u.pages.dev", "/drive/admin", "one.one.one.one", "tinyurl.com",
            "snvhost.com", "google.com/search", "t.me/", "telegram", "facebook.com",
            "twitter.com", "x.com/"
        ).any { lowerHref.contains(it) }
        if (blockedText || blockedUrl) return false

        val downloadText = text.contains("download")
        val downloadClass = classes.contains("btn-success") || classes.contains("btn-danger")
        val fileUrl = lowerHref.contains("files.fbxxcdn.workers.dev") ||
            lowerHref.contains("r2.cloudflarestorage.com") ||
            lowerHref.contains("hubcloud.php") ||
            lowerHref.contains("/re/gpdl.php") ||
            lowerHref.contains(".mkv") ||
            lowerHref.contains(".mp4")
        return downloadText || downloadClass || fileUrl
    }

    private fun downloadServerLabel(text: String, url: String): String {
        val label = text.trim()
        return when {
            label.contains("fslv2", ignoreCase = true) -> "FSLv2"
            label.contains("fsl", ignoreCase = true) -> "FSL Server"
            label.contains("10gbps", ignoreCase = true) -> "HubCloud 10Gbps"
            label.contains("download file", ignoreCase = true) -> "HubCloud File"
            label.contains("s3", ignoreCase = true) -> "S3 Server"
            url.contains("files.fbxxcdn.workers.dev", ignoreCase = true) -> "FSL Server"
            url.contains("r2.cloudflarestorage.com", ignoreCase = true) -> "R2 Server"
            url.contains("gpdl.php", ignoreCase = true) -> "HubCloud 10Gbps"
            else -> "HubCloud"
        }
    }

    private fun isMediatorLink(href: String): Boolean {
        return href.contains("greenmotors", ignoreCase = true) ||
            href.contains("greenmountmotors", ignoreCase = true)
    }

    private fun serverLabel(text: String): String {
        val label = cleanText(text)
        return when {
            label.contains("hubdrive", ignoreCase = true) -> "HubDrive"
            label.contains("hubcloud", ignoreCase = true) -> "HubCloud"
            label.isNotEmpty() -> label.take(30)
            else -> "HubCloud"
        }
    }

    private fun detectQuality(vararg texts: String?): String {
        val combined = texts.filterNotNull().joinToString(" ")
        return QUALITY_REGEX.find(combined)?.value?.lowercase(Locale.US).orEmpty()
    }

    private fun encodeEntry(quality: String, tag: String, server: String, url: String): String {
        fun clean(value: String): String = value
            .replace('|', '/')
            .replace('\n', ' ')
            .replace('\r', ' ')
            .trim()
        return listOf(
            clean(quality),
            clean(tag).take(140),
            clean(server).take(40),
            clean(url)
        ).joinToString("|")
    }

    private fun decodeEntries(data: String): List<LinkEntry> {
        return data.lineSequence().mapNotNull { line ->
            val parts = line.split('|', limit = 4)
            if (parts.size < 4) return@mapNotNull null
            val url = parts[3].trim()
            if (!url.startsWith("http://", ignoreCase = true) &&
                !url.startsWith("https://", ignoreCase = true)
            ) {
                return@mapNotNull null
            }
            LinkEntry(
                quality = parts[0].trim(),
                tag = parts[1].trim(),
                server = parts[2].trim(),
                url = url
            )
        }.toList()
    }

    private fun absoluteUrl(url: String): String {
        val trimmed = url.trim()
        return when {
            trimmed.startsWith("http://", ignoreCase = true) ||
                trimmed.startsWith("https://", ignoreCase = true) -> trimmed
            trimmed.startsWith("//") -> "https:$trimmed"
            trimmed.startsWith("/") -> "$mainUrl$trimmed"
            else -> "$mainUrl/$trimmed"
        }
    }

    private fun resolveUrl(base: String, href: String): String {
        val trimmed = href.trim()
        if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            return trimmed
        }
        if (trimmed.startsWith("//")) return "https:$trimmed"
        return runCatching { URI(base).resolve(trimmed).toString() }.getOrDefault(trimmed)
    }

    private fun originOf(url: String): String {
        val origin = Regex("""^(https?://[^/]+)""", RegexOption.IGNORE_CASE).find(url)?.value
        return if (origin.isNullOrBlank()) "https://gamerxyt.com/" else "$origin/"
    }

    private fun extractYear(value: String?): Int? {
        if (value.isNullOrBlank()) return null
        return YEAR_REGEX.find(value)?.value?.toIntOrNull()
    }

    private fun firstNonBlank(vararg values: String?): String? {
        return values.firstOrNull { !it.isNullOrBlank() }?.trim()
    }

    private fun cleanText(value: String): String {
        return value.replace(Regex("""\s+"""), " ").trim()
    }
}
