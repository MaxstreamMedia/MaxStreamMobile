package com.nuvio.app.features.plugins.cloudstream

import android.util.Log
import com.lagradost.cloudstream3.AnimeLoadResponse
import com.lagradost.cloudstream3.AnimeSearchResponse
import com.lagradost.cloudstream3.Episode
import com.lagradost.cloudstream3.LiveStreamLoadResponse
import com.lagradost.cloudstream3.LoadResponse
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.MovieLoadResponse
import com.lagradost.cloudstream3.MovieSearchResponse
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.TvSeriesLoadResponse
import com.lagradost.cloudstream3.TvSeriesSearchResponse
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.metaproviders.TmdbProvider
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.Qualities
import com.nuvio.app.features.plugins.PluginRuntimeResult
import com.nuvio.app.features.plugins.PluginSubtitleResult
import com.nuvio.app.features.tmdb.TmdbMetadataService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.net.UnknownHostException
import java.util.Collections

private const val TAG = "ExternalExtensionRunner"
private const val MIN_TITLE_SIMILARITY = 0.65
private const val LOADLINKS_TIMEOUT_MS = 20_000L

/**
 * Executes Cloudstream .cs3 extensions by translating TMDB IDs into
 * search/load/loadLinks or TmdbProvider calls and returning [PluginRuntimeResult]s.
 */
internal object ExternalExtensionRunner {
    suspend fun execute(
        scraperId: String,
        tmdbId: String,
        mediaType: String,
        season: Int?,
        episode: Int?,
        fallbackTitle: String? = null,
        fallbackYear: Int? = null,
    ): List<PluginRuntimeResult> = withContext(Dispatchers.IO) {
        ExternalExtensionLoader.ensureExtractorsLoaded(listOf(scraperId))

        val api = ExternalExtensionLoader.getApi(scraperId)
        if (api == null) {
            Log.e(TAG, "No API loaded for scraper: $scraperId")
            return@withContext emptyList()
        }

        try {
            if (api is TmdbProvider) {
                executeTmdbProvider(api, tmdbId, mediaType, season, episode)
            } else {
                executeSearchBased(api, tmdbId, mediaType, season, episode, fallbackTitle, fallbackYear)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Extension ${api.name} failed: ${e.javaClass.simpleName}: ${e.message}", e)
            emptyList()
        } catch (e: Error) {
            Log.e(TAG, "Extension ${api.name} error: ${extractMissingClass(e) ?: e.message}", e)
            emptyList()
        }
    }

    private suspend fun executeTmdbProvider(
        api: MainAPI,
        tmdbId: String,
        mediaType: String,
        season: Int?,
        episode: Int?,
    ): List<PluginRuntimeResult> {
        val tmdbIdInt = tmdbId.toIntOrNull()
        val isMovie = mediaType.lowercase() == "movie"
        val type = if (isMovie) "movie" else "tv"

        val loadJson = """{"id":$tmdbIdInt,"type":"$type"}"""
        val loadResponse = try {
            api.load(loadJson)
        } catch (e: Exception) {
            Log.w(TAG, "TmdbProvider ${api.name} load(json) threw: ${e.javaClass.simpleName}: ${e.message?.take(100)}")
            null
        } catch (e: Error) {
            Log.w(TAG, "TmdbProvider ${api.name} load(json) error: ${extractMissingClass(e) ?: e.message?.take(100)}")
            null
        }

        if (loadResponse != null) {
            val data = extractData(loadResponse, season, episode)
            if (data != null) {
                return executeTmdbLoadLinks(api, data)
            }
        }

        val tmdbUrl = if (isMovie) {
            "https://www.themoviedb.org/movie/$tmdbId"
        } else {
            "https://www.themoviedb.org/tv/$tmdbId"
        }
        val fallbackResponse = try {
            api.load(tmdbUrl)
        } catch (_: Throwable) {
            null
        }

        if (fallbackResponse != null) {
            val data = extractData(fallbackResponse, season, episode)
            if (data != null) {
                return executeTmdbLoadLinks(api, data)
            }
        }

        return emptyList()
    }

    private suspend fun executeTmdbLoadLinks(
        api: MainAPI,
        data: String,
    ): List<PluginRuntimeResult> {
        val links = Collections.synchronizedList(mutableListOf<ExtractorLink>())
        val subtitles = Collections.synchronizedList(mutableListOf<SubtitleFile>())

        withTimeoutOrNull(LOADLINKS_TIMEOUT_MS) {
            try {
                api.loadLinks(
                    data = data,
                    isCasting = false,
                    subtitleCallback = { subtitles.add(it) },
                    callback = { links.add(it) },
                )
            } catch (e: Throwable) {
                Log.w(TAG, "TmdbProvider ${api.name} loadLinks error: ${e.message} (${links.size} links)")
            }
        }

        if (links.isEmpty()) return emptyList()
        val domainSubtitles = subtitles.toPluginSubtitles()
        return links.filterValid().map { it.toPluginRuntimeResult(api.name, domainSubtitles) }
    }

    private suspend fun executeSearchBased(
        api: MainAPI,
        tmdbId: String,
        mediaType: String,
        season: Int?,
        episode: Int?,
        fallbackTitle: String? = null,
        fallbackYear: Int? = null,
    ): List<PluginRuntimeResult> {
        val enrichment = TmdbMetadataService.fetchEnrichmentForPlugin(tmdbId, mediaType)
        val title = enrichment?.localizedTitle?.takeIf { it.isNotBlank() }
            ?: fallbackTitle?.takeIf { it.isNotBlank() }
            ?: return emptyList()
        val year = enrichment?.releaseInfo?.take(4)?.toIntOrNull() ?: fallbackYear

        val candidateTitles = buildList {
            add(title)
            enrichment?.originalTitle
                ?.takeIf { it.isNotBlank() && !it.equals(title, ignoreCase = true) && isLatinScript(it) }
                ?.let(::add)
        }

        var outcome = trySearch(api, title)
        var searchResults = outcome.items
        var hostDead = outcome.hostUnreachable
        var unsupported = outcome.unsupported

        if (searchResults.isNullOrEmpty() && !hostDead && !unsupported && title.contains(Regex("[:\\-–—]"))) {
            val simplified = title.replace(Regex("[:\\-–—]"), " ").replace(Regex("\\s+"), " ").trim()
            outcome = trySearch(api, simplified)
            searchResults = outcome.items
            if (outcome.hostUnreachable) hostDead = true
            if (outcome.unsupported) unsupported = true
        }

        if (searchResults.isNullOrEmpty() && !hostDead && !unsupported) {
            val alts = candidateTitles.drop(1)
            if (alts.isNotEmpty()) {
                val altOutcomes = coroutineScope {
                    alts.map { alt -> async { alt to trySearch(api, alt) } }.awaitAll()
                }
                altOutcomes.firstOrNull { it.second.hostUnreachable }?.let { hostDead = true }
                altOutcomes.firstOrNull { it.second.unsupported }?.let { unsupported = true }
                if (!hostDead && !unsupported) {
                    altOutcomes.firstOrNull { !it.second.items.isNullOrEmpty() }?.let { (_, o) ->
                        searchResults = o.items
                    }
                }
            }
        }

        if (searchResults.isNullOrEmpty()) return emptyList()

        val bestMatch = findBestMatch(searchResults, candidateTitles, year, mediaType) ?: return emptyList()
        val loadResponse = try {
            api.load(bestMatch.url)
        } catch (_: Throwable) {
            null
        } ?: return emptyList()

        val data = extractData(loadResponse, season, episode) ?: return emptyList()
        val links = Collections.synchronizedList(mutableListOf<ExtractorLink>())
        val subtitles = Collections.synchronizedList(mutableListOf<SubtitleFile>())

        val success = withTimeoutOrNull(LOADLINKS_TIMEOUT_MS) {
            try {
                api.loadLinks(
                    data = data,
                    isCasting = false,
                    subtitleCallback = { subtitles.add(it) },
                    callback = { links.add(it) },
                )
            } catch (_: Throwable) {
                false
            }
        }

        if (success != true && links.isEmpty()) return emptyList()
        val domainSubtitles = subtitles.toPluginSubtitles()
        return links.filterValid().map { it.toPluginRuntimeResult(api.name, domainSubtitles) }
    }

    private fun getSearchResponseYear(result: SearchResponse): Int? = when (result) {
        is MovieSearchResponse -> result.year
        is TvSeriesSearchResponse -> result.year
        is AnimeSearchResponse -> result.year
        else -> null
    }

    private fun findBestMatch(
        results: List<SearchResponse>,
        candidateTitles: List<String>,
        targetYear: Int?,
        mediaType: String,
    ): SearchResponse? {
        val isMovie = mediaType.lowercase() == "movie"
        val movieTypes = setOf(TvType.Movie, TvType.AnimeMovie, TvType.Documentary)
        val tvTypes = setOf(TvType.TvSeries, TvType.Anime, TvType.OVA, TvType.Cartoon, TvType.AsianDrama)
        val catchAllTvTypes = setOf(TvType.Anime, TvType.OVA, TvType.AsianDrama)

        return results
            .mapNotNull { result ->
                val resultType = result.type
                val resultYear = getSearchResponseYear(result)
                val titleSimilarity = candidateTitles.maxOf { calculateSimilarity(result.name, it) }
                val isExactTitle = titleSimilarity >= 0.95

                if (resultType != null && !isExactTitle) {
                    val typeOk = if (isMovie) resultType in movieTypes else resultType in tvTypes
                    if (!typeOk) return@mapNotNull null
                }
                if (!isMovie && resultType in catchAllTvTypes && titleSimilarity < 0.9) {
                    return@mapNotNull null
                }
                if (targetYear != null && resultYear != null && kotlin.math.abs(targetYear - resultYear) > 1) {
                    return@mapNotNull null
                }

                val yearBonus = if (targetYear != null && resultYear == targetYear) 0.15 else 0.0
                val typeBonus = when {
                    resultType == null -> 0.0
                    isMovie && resultType in movieTypes -> 0.05
                    !isMovie && resultType in tvTypes -> 0.05
                    else -> 0.0
                }
                result to (titleSimilarity + yearBonus + typeBonus)
            }
            .filter { it.second >= MIN_TITLE_SIMILARITY }
            .maxByOrNull { it.second }
            ?.first
    }

    private data class SearchOutcome(
        val items: List<SearchResponse>?,
        val hostUnreachable: Boolean = false,
        val unsupported: Boolean = false,
    )

    private suspend fun trySearch(api: MainAPI, query: String): SearchOutcome = try {
        SearchOutcome(api.search(query, 1)?.items)
    } catch (_: UnknownHostException) {
        SearchOutcome(null, hostUnreachable = true)
    } catch (_: NotImplementedError) {
        SearchOutcome(null, unsupported = true)
    } catch (_: Throwable) {
        SearchOutcome(null)
    }

    private fun isLatinScript(s: String): Boolean {
        val letters = s.filter(Char::isLetter)
        if (letters.isEmpty()) return true
        val latinCount = letters.count { c ->
            when (Character.UnicodeBlock.of(c)) {
                Character.UnicodeBlock.BASIC_LATIN,
                Character.UnicodeBlock.LATIN_1_SUPPLEMENT,
                Character.UnicodeBlock.LATIN_EXTENDED_A,
                Character.UnicodeBlock.LATIN_EXTENDED_B,
                Character.UnicodeBlock.LATIN_EXTENDED_ADDITIONAL,
                -> true
                else -> false
            }
        }
        return latinCount.toDouble() / letters.length >= 0.7
    }

    private fun extractData(
        response: LoadResponse,
        season: Int?,
        episode: Int?,
    ): String? = when (response) {
        is MovieLoadResponse -> response.dataUrl
        is LiveStreamLoadResponse -> response.dataUrl
        is TvSeriesLoadResponse -> findEpisode(response.episodes, season, episode)?.data
        is AnimeLoadResponse -> findEpisode(response.episodes.values.flatten(), season, episode)?.data
        else -> null
    }

    private fun findEpisode(episodes: List<Episode>, season: Int?, episode: Int?): Episode? {
        val index = matchPluginEpisodeIndex(
            entries = episodes.map { it.season to it.episode },
            season = season,
            episode = episode,
        ) ?: return null
        return episodes.getOrNull(index)
    }

    private fun matchPluginEpisodeIndex(
        entries: List<Pair<Int?, Int?>>,
        season: Int?,
        episode: Int?,
    ): Int? {
        if (entries.isEmpty() || episode == null) return null
        if (season != null) {
            return entries.indexOfFirst { (s, e) -> s == season && e == episode }.takeIf { it >= 0 }
        }
        val absolute = entries.indexOfFirst { (s, e) -> e == episode && s == null }
        if (absolute >= 0) return absolute
        return entries.indexOfFirst { (_, e) -> e == episode }.takeIf { it >= 0 }
    }

    private fun calculateSimilarity(s1: String, s2: String): Double {
        val a = s1.lowercase().trim()
        val b = s2.lowercase().trim()
        if (a == b) return 1.0
        if (a.isEmpty() || b.isEmpty()) return 0.0

        val aNorm = normalizeTitleForMatch(a)
        val bNorm = normalizeTitleForMatch(b)
        if (aNorm == bNorm) return 0.95
        if (aNorm.isEmpty() || bNorm.isEmpty()) return 0.0

        if (aNorm.contains(bNorm) || bNorm.contains(aNorm)) {
            val shortLen = minOf(aNorm.length, bNorm.length).toDouble()
            val longLen = maxOf(aNorm.length, bNorm.length).toDouble()
            if (shortLen / longLen >= 0.8) return 0.85
        }

        val distance = levenshteinDistance(aNorm, bNorm)
        val maxLen = maxOf(aNorm.length, bNorm.length)
        return 1.0 - (distance.toDouble() / maxLen)
    }

    private fun normalizeTitleForMatch(lowered: String): String {
        return lowered
            .replace(Regex("\\(\\d{4}\\)"), " ")
            .replace(Regex("\\b\\d{4}\\b"), " ")
            .replace(Regex("\\b(temporada|season)\\s*\\d+\\b"), " ")
            .replace(Regex("\\b[st]\\d{1,2}\\b"), " ")
            .replace(Regex("\\b(part|parte)\\s*\\d+\\b"), " ")
            .replace(Regex("\\b(latino|castellano|subtitulado|sub\\s*espa(ñ|n)ol|espa(ñ|n)ol|dual|vose|vostfr|subbed|dubbed)\\b"), " ")
            .replace(Regex("[:\\-–—]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    private fun levenshteinDistance(s1: String, s2: String): Int {
        val m = s1.length
        val n = s2.length
        val dp = Array(m + 1) { IntArray(n + 1) }
        for (i in 0..m) dp[i][0] = i
        for (j in 0..n) dp[0][j] = j
        for (i in 1..m) {
            for (j in 1..n) {
                val cost = if (s1[i - 1] == s2[j - 1]) 0 else 1
                dp[i][j] = minOf(dp[i - 1][j] + 1, dp[i][j - 1] + 1, dp[i - 1][j - 1] + cost)
            }
        }
        return dp[m][n]
    }

    private fun extractMissingClass(e: Error): String? {
        val msg = e.message ?: return null
        val match = Regex("""(?:L?)([\w/.]+)(?:;)?""").find(msg)
        return match?.groupValues?.get(1)?.replace('/', '.')
    }

    private fun List<ExtractorLink>.filterValid(): List<ExtractorLink> {
        return filter { link ->
            val url = link.url
            url.isNotBlank() &&
                url != "error" &&
                url != "null" &&
                (url.startsWith("http://") || url.startsWith("https://"))
        }
    }

    private fun List<SubtitleFile>.toPluginSubtitles(): List<PluginSubtitleResult> {
        return mapNotNull { file ->
            val subUrl = file.url.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val lang = file.lang.takeIf { it.isNotBlank() } ?: "Unknown"
            val fileHeaders = runCatching {
                val prop = file.javaClass.methods.find { it.name == "getHeaders" }
                @Suppress("UNCHECKED_CAST")
                prop?.invoke(file) as? Map<String, String>
            }.getOrNull()?.ifEmpty { null }

            PluginSubtitleResult(
                url = subUrl,
                language = lang,
                name = lang,
                headers = fileHeaders,
            )
        }
    }

    private fun ExtractorLink.toPluginRuntimeResult(
        providerName: String,
        subtitles: List<PluginSubtitleResult>,
    ): PluginRuntimeResult {
        val qualityStr = Qualities.getStringByInt(quality).ifEmpty { null }
        val streamType = when (type) {
            ExtractorLinkType.M3U8 -> "hls"
            ExtractorLinkType.DASH -> "dash"
            else -> null
        }
        val allHeaders = buildMap {
            putAll(headers)
            if (referer.isNotBlank()) put("Referer", referer)
        }

        return PluginRuntimeResult(
            title = name,
            name = source,
            url = url,
            quality = qualityStr,
            type = streamType,
            headers = allHeaders.ifEmpty { null },
            provider = providerName,
            subtitles = subtitles.ifEmpty { null },
        )
    }
}
