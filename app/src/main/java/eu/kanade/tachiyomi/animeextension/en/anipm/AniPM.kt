package eu.kanade.tachiyomi.animeextension.en.anipm

import eu.kanade.tachiyomi.animesource.model.AnimeFilter
import eu.kanade.tachiyomi.animesource.model.AnimeFilterList
import eu.kanade.tachiyomi.animesource.model.AnimesPage
import eu.kanade.tachiyomi.animesource.model.SAnime
import eu.kanade.tachiyomi.animesource.model.SEpisode
import eu.kanade.tachiyomi.animesource.model.Track
import eu.kanade.tachiyomi.animesource.model.Video
import eu.kanade.tachiyomi.animesource.online.AnimeHttpSource
import eu.kanade.tachiyomi.network.GET
import kotlinx.serialization.json.Json
import okhttp3.Headers
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import okhttp3.Response
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

class AniPM : AnimeHttpSource() {

    override val name = "AniPM"

    override val baseUrl = "https://anipm.pk"

    override val lang = "en"

    override val supportsLatest = true

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    private val isoDateFormat by lazy {
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
    }

    override fun headersBuilder(): Headers.Builder = super.headersBuilder()
        .add("Referer", "$baseUrl/")
        .add("Origin", baseUrl)

    // ============================== Popular ===============================

    override fun popularAnimeRequest(page: Int): Request =
        GET("$baseUrl/api/anime/browse?sort=popular&page=$page", headers)

    override fun popularAnimeParse(response: Response): AnimesPage {
        val data = json.decodeFromString<PagedListDto>(response.body?.string().orEmpty())
        val list = data.items.mapNotNull(::toSAnime)
        return AnimesPage(list, data.hasNextPage)
    }

    // =============================== Latest ===============================

    override fun latestUpdatesRequest(page: Int): Request =
        GET("$baseUrl/api/anime/latest-episodes?page=$page", headers)

    override fun latestUpdatesParse(response: Response): AnimesPage {
        val data = json.decodeFromString<PagedListDto>(response.body?.string().orEmpty())
        val list = data.items.mapNotNull(::toSAnime)
        return AnimesPage(list, data.hasNextPage)
    }

    // =============================== Search ===============================

    override fun searchAnimeRequest(page: Int, query: String, filters: AnimeFilterList): Request {
        val trimmed = query.trim()
        if (trimmed.isNotEmpty()) {
            val url = "$baseUrl/api/anime/search".toHttpUrl().newBuilder()
                .addQueryParameter("q", trimmed)
                .build()
            return GET(url, headers)
        }

        val sortFilter = filters.filterIsInstance<SortFilter>().firstOrNull()
        val sortValue = sortFilter?.selectedValue() ?: "trending"
        val formatValue = filters.filterIsInstance<FormatFilter>().firstOrNull()?.selectedValue().orEmpty()
        val statusValue = filters.filterIsInstance<StatusFilter>().firstOrNull()?.selectedValue().orEmpty()
        val languageValue = filters.filterIsInstance<LanguageFilter>().firstOrNull()?.selectedValue().orEmpty()
        val genreValue = filters.filterIsInstance<GenreFilter>().firstOrNull()?.selectedValue().orEmpty()
        val studioValue = filters.filterIsInstance<StudioFilter>().firstOrNull()?.selectedValue().orEmpty()

        val urlBuilder = "$baseUrl/api/anime/browse".toHttpUrl().newBuilder()
            .addQueryParameter("sort", sortValue)
            .addQueryParameter("page", page.toString())
        if (formatValue.isNotEmpty()) urlBuilder.addQueryParameter("format", formatValue)
        if (statusValue.isNotEmpty()) urlBuilder.addQueryParameter("status", statusValue)
        if (languageValue.isNotEmpty()) urlBuilder.addQueryParameter("language", languageValue)
        if (genreValue.isNotEmpty()) urlBuilder.addQueryParameter("genre", genreValue)
        if (studioValue.isNotEmpty()) urlBuilder.addQueryParameter("studio", studioValue)
        return GET(urlBuilder.build(), headers)
    }

    override fun searchAnimeParse(response: Response): AnimesPage {
        val body = response.body?.string().orEmpty()
        val isSearchEndpoint = response.request.url.encodedPath.endsWith("/search")
        return if (isSearchEndpoint) {
            val data = json.decodeFromString<SearchResponseDto>(body)
            AnimesPage(data.items.mapNotNull(::toSAnime), hasNextPage = false)
        } else {
            val data = json.decodeFromString<PagedListDto>(body)
            AnimesPage(data.items.mapNotNull(::toSAnime), data.hasNextPage)
        }
    }

    // =========================== Anime Details ============================

    override fun getAnimeUrl(anime: SAnime): String {
        val (source, id) = parseRef(anime.url)
        return if (source == "anilist") {
            "$baseUrl/anime/$id"
        } else {
            "$baseUrl/anime/$id"
        }
    }

    override fun animeDetailsRequest(anime: SAnime): Request {
        val (source, id) = parseRef(anime.url)
        val endpoint = if (source == "anilist") {
            "$baseUrl/api/anime/ani/$id"
        } else {
            "$baseUrl/api/anime/series/$id"
        }
        return GET(endpoint, headers)
    }

    override fun animeDetailsParse(response: Response): SAnime {
        val data = json.decodeFromString<AnimeItemDto>(response.body?.string().orEmpty())
        return SAnime.create().apply {
            title = data.title
            thumbnail_url = coverUrl(data.poster)
            description = data.synopsis.orEmpty()
            author = data.studios.joinToString(", ")
            genre = data.genres.joinToString(", ")
            status = mapStatus(data.status)
            url = itemRef(data)
        }
    }

    // ============================== Episodes ==============================

    override fun episodeListRequest(anime: SAnime): Request = animeDetailsRequest(anime)

    override fun episodeListParse(response: Response): List<SEpisode> {
        val data = json.decodeFromString<AnimeItemDto>(response.body?.string().orEmpty())
        val source = if (data.source == "anilist") "anilist" else "settlar"
        val id = if (source == "anilist") data.anilistId ?: data.id.toString() else data.id.toString()

        return data.episodes.map { ep ->
            val epLabel = formatEpNumber(ep.number)
            val defaultName = "Episode $epLabel"
            val rawTitle = ep.title?.trim().orEmpty()
            val fullName = if (rawTitle.isNotEmpty() && !rawTitle.equals(defaultName, ignoreCase = true)) {
                "$defaultName: $rawTitle"
            } else {
                defaultName
            }

            val langs = buildList {
                if (ep.sub) add("Sub")
                if (ep.dub) add("Dub")
            }

            SEpisode.create().apply {
                name = fullName
                episode_number = ep.number
                url = "$source|$id|$epLabel"
                date_upload = parseDate(ep.aired)
                scanlator = langs.joinToString(" / ")
            }
        }.reversed()
    }

    // ============================ Video Links =============================

    override fun videoListRequest(episode: SEpisode): Request {
        val parts = episode.url.split("|")
        require(parts.size >= 3) { "Invalid episode reference: ${episode.url}" }
        val (source, id, ep) = parts
        val url = "$baseUrl/api/anime/playback-bootstrap/$source/$id".toHttpUrl().newBuilder()
            .addQueryParameter("ep", ep)
            .addQueryParameter("lang", "sub")
            .build()
        return GET(url, headers)
    }

    override fun videoListParse(response: Response): List<Video> {
        val bootstrap = json.decodeFromString<PlaybackBootstrapDto>(response.body?.string().orEmpty())
        val selection = bootstrap.settlarSelection ?: return emptyList()

        val ep = response.request.url.queryParameter("ep") ?: return emptyList()
        val pathSegments = response.request.url.pathSegments
        val source = pathSegments.getOrNull(pathSegments.size - 2).orEmpty()
        val pathId = pathSegments.lastOrNull().orEmpty()
        val anilistId = if (source == "anilist") pathId else bootstrap.core?.anilistId.orEmpty()

        val videos = mutableListOf<Video>()

        // 1. Try Beta Server direct multi-audio HLS stream (.m3u8)
        if (anilistId.isNotBlank()) {
            runCatching {
                val epInt = ep.toDoubleOrNull()?.toInt() ?: return@runCatching
                client.newCall(GET("$baseUrl/api/anime/beta-server/$anilistId", headers)).execute().use { betaRes ->
                    if (!betaRes.isSuccessful) return@use
                    val beta = json.decodeFromString<BetaServerDto>(betaRes.body?.string().orEmpty())
                    if (!beta.available || epInt !in beta.episodes) return@use
                    val watchPath = beta.path?.removePrefix("/watch/")?.takeIf { it.isNotBlank() } ?: return@use
                    val split = watchPath.lastIndexOf('-')
                    if (split <= 0) return@use
                    val origin = beta.origin?.removeSuffix("/")?.takeIf { it.isNotBlank() } ?: return@use
                    val slug = watchPath.substring(0, split)
                    val betaId = watchPath.substring(split + 1)
                    val masterUrl = "$origin/hls/$betaId-$slug/E${"%04d".format(epInt)}/master.m3u8"
                    val betaHeaders = headersBuilder()
                        .removeAll("Origin")
                        .set("Referer", "$origin/")
                        .build()
                    videos.add(
                        Video(
                            url = masterUrl,
                            quality = "AniPM - Multi Audio (HLS)",
                            videoUrl = masterUrl,
                            headers = betaHeaders,
                        ),
                    )
                }
            }
        }

        val pkg = bootstrap.anipmPackages?.episodes?.get(ep)

        val channels = buildList {
            if (bootstrap.availability?.sub == true) {
                add("sub" to "AniPM - Sub (Soft)")
                if (pkg?.subhard == true) {
                    add("subhard" to "AniPM - Sub (Hard)")
                }
            }
            if (bootstrap.availability?.dub == true) {
                add("dub" to "AniPM - Dub (Soft)")
                if (pkg?.dubhard == true) {
                    add("dubhard" to "AniPM - Dub (Hard)")
                }
            }
            if (isEmpty()) {
                add("sub" to "AniPM - Sub")
            }
        }

        val settlarPlayHeaders = headersBuilder()
            .removeAll("Origin")
            .set("Referer", "https://embed.settlar.io/")
            .build()
        val settlarApiHeaders = headersBuilder()
            .removeAll("Origin")
            .set("Referer", "https://embed.settlar.io/embed/v1")
            .set("Accept", "application/json")
            .build()

        for ((channel, label) in channels) {
            val sessionUrl = "$baseUrl/api/anime/settlar/session".toHttpUrl().newBuilder()
                .addQueryParameter("selection", selection)
                .addQueryParameter("provider", "anipm")
                .addQueryParameter("ep", ep)
                .addQueryParameter("channel", channel)
                .addQueryParameter("telemetry", "0")
                .build()

            runCatching {
                client.newCall(GET(sessionUrl, headers)).execute().use { sessRes ->
                    if (!sessRes.isSuccessful) return@use
                    val sess = json.decodeFromString<SettlarSessionDto>(sessRes.body?.string().orEmpty())
                    val embedUrl = sess.embedUrl ?: return@use
                    val token = Regex("""t=([^&]+)""").find(embedUrl)?.groupValues?.getOrNull(1)
                    if (token != null) {
                        client.newCall(GET("https://embed.settlar.io/api/embed/session?t=$token", settlarApiHeaders)).execute().use { streamRes ->
                            if (!streamRes.isSuccessful) return@use
                            val stream = json.decodeFromString<SettlarStreamDto>(streamRes.body?.string().orEmpty())
                            val master = stream.source?.takeIf { it.startsWith("http") } ?: return@use
                            val tracks = stream.subtitles.mapNotNull { sub ->
                                val subUrl = sub.url?.takeIf { it.startsWith("http") } ?: return@mapNotNull null
                                Track(subUrl, sub.label ?: "English")
                            }
                            videos.add(
                                Video(
                                    url = master,
                                    quality = label,
                                    videoUrl = master,
                                    headers = settlarPlayHeaders,
                                    subtitleTracks = tracks,
                                ),
                            )
                        }
                    }
                }
            }
        }

        return videos
    }

    // ============================== Filters ===============================

    override fun getFilterList(): AnimeFilterList = AnimeFilterList(
        SortFilter(),
        FormatFilter(),
        StatusFilter(),
        LanguageFilter(),
        GenreFilter(),
        StudioFilter(),
    )

    private class SortFilter : AnimeFilter.Select<String>(
        "Sort",
        arrayOf("Trending", "Popular", "Top Rated", "MAL Rating", "Newest", "A-Z", "Most Episodes"),
    ) {
        private val sortValues = arrayOf("trending", "popular", "score", "mal", "newest", "title", "episodes")
        fun selectedValue(): String = sortValues[state]
    }

    private class FormatFilter : AnimeFilter.Select<String>(
        "Format",
        arrayOf("Any", "TV", "Movie", "OVA", "ONA", "Special"),
    ) {
        private val formatValues = arrayOf("", "TV", "Movie", "OVA", "ONA", "Special")
        fun selectedValue(): String = formatValues[state]
    }

    private class StatusFilter : AnimeFilter.Select<String>(
        "Status",
        arrayOf("Any", "Releasing", "Finished"),
    ) {
        private val statusValues = arrayOf("", "Releasing", "Finished")
        fun selectedValue(): String = statusValues[state]
    }

    private class LanguageFilter : AnimeFilter.Select<String>(
        "Language",
        arrayOf("Any", "Sub", "Dub"),
    ) {
        private val langValues = arrayOf("", "sub", "dub")
        fun selectedValue(): String = langValues[state]
    }

    private class GenreFilter : AnimeFilter.Select<String>(
        "Genre",
        arrayOf(
            "Any", "Action", "Adventure", "Comedy", "Drama", "Fantasy",
            "Horror", "Mystery", "Psychological", "Romance", "Sci-Fi",
            "Slice of Life", "Sports", "Supernatural", "Thriller",
        ),
    ) {
        fun selectedValue(): String = if (state == 0) "" else values[state]
    }

    private class StudioFilter : AnimeFilter.Select<String>(
        "Studio",
        arrayOf(
            "Any", "Toei Animation", "Sunrise", "J.C.Staff", "Madhouse",
            "Production I.G", "Studio Deen", "TMS Entertainment", "Studio Pierrot",
            "A-1 Pictures", "Bones", "Kyoto Animation", "MAPPA", "Wit Studio",
            "CloverWorks", "ufotable", "David Production", "P.A. Works",
            "Shaft", "Trigger", "Doga Kobo", "Silver Link.", "LIDENFILMS",
        ),
    ) {
        fun selectedValue(): String = if (state == 0) "" else values[state]
    }

    // ============================== Helpers ===============================

    private fun toSAnime(item: AnimeItemDto): SAnime? {
        if (item.title.isBlank()) return null
        return SAnime.create().apply {
            title = item.title
            thumbnail_url = coverUrl(item.poster)
            url = itemRef(item)
        }
    }

    private fun itemRef(item: AnimeItemDto): String {
        val source = if (item.source == "anilist") "anilist" else "settlar"
        val id = if (source == "anilist") item.anilistId ?: item.id.toString() else item.id.toString()
        return "$source:$id"
    }

    private fun parseRef(ref: String): Pair<String, String> {
        val clean = ref.trim()
        return when {
            clean.startsWith("anilist:") -> "anilist" to clean.removePrefix("anilist:")
            clean.startsWith("settlar:") -> "settlar" to clean.removePrefix("settlar:")
            else -> "settlar" to clean
        }
    }

    private fun coverUrl(poster: String?): String {
        if (poster.isNullOrBlank()) return ""
        return if (poster.startsWith("http://") || poster.startsWith("https://")) {
            poster
        } else {
            baseUrl + if (poster.startsWith("/")) poster else "/$poster"
        }
    }

    private fun mapStatus(statusText: String?): Int {
        val s = statusText.orEmpty().lowercase(Locale.US)
        return when {
            s.contains("airing") || s.contains("releasing") || s.contains("ongoing") -> SAnime.ONGOING
            s.contains("finished") || s.contains("completed") -> SAnime.COMPLETED
            s.contains("cancel") -> SAnime.CANCELLED
            else -> SAnime.UNKNOWN
        }
    }

    private fun formatEpNumber(value: Float): String {
        val asInt = value.toInt()
        return if (value == asInt.toFloat()) asInt.toString() else value.toString()
    }

    private fun parseDate(raw: String?): Long {
        if (raw.isNullOrBlank()) return 0L
        return runCatching {
            isoDateFormat.parse(raw.take(19))?.time ?: 0L
        }.getOrDefault(0L)
    }
}
