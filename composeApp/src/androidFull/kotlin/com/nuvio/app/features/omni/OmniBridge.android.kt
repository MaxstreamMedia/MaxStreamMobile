package com.nuvio.app.features.omni

import android.util.Log
import com.lagradost.cloudstream3.AnimeLoadResponse
import com.lagradost.cloudstream3.AnimeSearchResponse
import com.lagradost.cloudstream3.MainPageRequest
import com.lagradost.cloudstream3.MovieLoadResponse
import com.lagradost.cloudstream3.MovieSearchResponse
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.TvSeriesLoadResponse
import com.lagradost.cloudstream3.TvSeriesSearchResponse
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.Qualities
import com.nuvio.app.features.plugins.CLOUDSTREAM_CODE_PREFIX
import com.nuvio.app.features.plugins.PluginRepository
import com.nuvio.app.features.plugins.cloudstream.ExternalExtensionLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Collections

actual object OmniBridge {
    actual val isSupported: Boolean = true

    private fun allEnabledCloudStreamIds(primaryId: String): List<String> {
        val enabledIds = PluginRepository.uiState.value.scrapers
            .filter { it.enabled && it.code.startsWith(CLOUDSTREAM_CODE_PREFIX) }
            .map { it.id }
        return buildList {
            add(primaryId)
            enabledIds.forEach { if (it != primaryId) add(it) }
        }
    }

    private fun resolveApi(scraperId: String): com.lagradost.cloudstream3.MainAPI? {
        ExternalExtensionLoader.ensureExtractorsLoaded(allEnabledCloudStreamIds(scraperId))
        val existing = ExternalExtensionLoader.getApi(scraperId)
        if (existing != null) return existing
        val scraper = PluginRepository.uiState.value.scrapers.firstOrNull { it.id == scraperId }
        if (scraper != null && scraper.code.startsWith(CLOUDSTREAM_CODE_PREFIX)) {
            val url = scraper.code.removePrefix(CLOUDSTREAM_CODE_PREFIX).trim()
            if (url.isNotBlank()) {
                kotlinx.coroutines.runBlocking {
                    ExternalExtensionLoader.downloadExtension(scraper.id, url)
                }
                ExternalExtensionLoader.ensureExtractorsLoaded(listOf(scraper.id))
            }
        }
        return ExternalExtensionLoader.getApi(scraperId)
    }

    actual suspend fun listProviders(): List<OmniProviderInfo> = withContext(Dispatchers.IO) {
        val scrapers = PluginRepository.uiState.value.scrapers
            .filter { it.enabled && it.code.startsWith(CLOUDSTREAM_CODE_PREFIX) }
        scrapers.map { scraper ->
            OmniProviderInfo(
                scraperId = scraper.id,
                name = scraper.name,
                language = scraper.contentLanguage.firstOrNull().orEmpty(),
                iconUrl = scraper.logo,
                repositoryUrl = scraper.repositoryUrl,
            )
        }
    }

    actual suspend fun loadHome(scraperId: String): Result<List<OmniCatalogRow>> = withContext(Dispatchers.IO) {
        runCatching {
            val api = resolveApi(scraperId) ?: error("Extension not loaded")
            val mainPages = api.mainPage
            if (mainPages.isEmpty()) {
                val resp = api.getMainPage(1, MainPageRequest(name = api.name, data = api.mainUrl, horizontalImages = false))
                val items = resp?.items.orEmpty()
                return@runCatching items.mapNotNull { list ->
                    val mapped = list.list.map { it.toOmniItem(scraperId) }
                    if (mapped.isEmpty()) null else OmniCatalogRow(title = list.name, items = mapped)
                }
            }
            val rows = mutableListOf<OmniCatalogRow>()
            for (pageData in mainPages.take(4)) {
                val resp = runCatching {
                    api.getMainPage(1, MainPageRequest(name = pageData.name, data = pageData.data, horizontalImages = pageData.horizontalImages))
                }.getOrNull() ?: continue
                resp.items.forEach { list ->
                    val mapped = list.list.map { it.toOmniItem(scraperId) }
                    if (mapped.isNotEmpty()) {
                        rows += OmniCatalogRow(title = list.name.ifBlank { pageData.name }, items = mapped)
                    }
                }
            }
            rows
        }
    }

    actual suspend fun search(scraperId: String, query: String): Result<List<OmniMediaItem>> = withContext(Dispatchers.IO) {
        runCatching {
            val api = resolveApi(scraperId) ?: error("Extension not loaded")
            val results = api.search(query.trim(), 1)?.items.orEmpty()
            results.map { it.toOmniItem(scraperId) }
        }
    }

    actual suspend fun loadDetail(scraperId: String, url: String): Result<OmniMediaDetail> = withContext(Dispatchers.IO) {
        runCatching {
            val api = resolveApi(scraperId) ?: error("Extension not loaded")
            val resp = api.load(url) ?: error("No detail returned")
            when (resp) {
                is MovieLoadResponse -> OmniMediaDetail(
                    title = resp.name,
                    url = resp.url,
                    posterUrl = resp.posterUrl,
                    plot = resp.plot,
                    year = resp.year,
                    directDataUrl = resp.dataUrl,
                )
                is TvSeriesLoadResponse -> OmniMediaDetail(
                    title = resp.name,
                    url = resp.url,
                    posterUrl = resp.posterUrl,
                    plot = resp.plot,
                    year = resp.year,
                    episodes = resp.episodes.mapIndexed { idx, ep ->
                        OmniEpisodeItem(
                            name = ep.name ?: "Episode ${ep.episode ?: (idx + 1)}",
                            dataUrl = ep.data,
                            season = ep.season,
                            episode = ep.episode,
                            posterUrl = ep.posterUrl,
                        )
                    },
                )
                is AnimeLoadResponse -> {
                    val eps = resp.episodes.values.flatten()
                    OmniMediaDetail(
                        title = resp.name,
                        url = resp.url,
                        posterUrl = resp.posterUrl,
                        plot = resp.plot,
                        year = resp.year,
                        episodes = eps.mapIndexed { idx, ep ->
                            OmniEpisodeItem(
                                name = ep.name ?: "Episode ${ep.episode ?: (idx + 1)}",
                                dataUrl = ep.data,
                                season = ep.season,
                                episode = ep.episode,
                                posterUrl = ep.posterUrl,
                            )
                        },
                    )
                }
                else -> OmniMediaDetail(
                    title = resp.name,
                    url = resp.url,
                    posterUrl = resp.posterUrl,
                    plot = resp.plot,
                    year = resp.year,
                    directDataUrl = resp.url,
                )
            }
        }
    }

    actual suspend fun loadLinks(scraperId: String, dataUrl: String): Result<List<OmniStreamLink>> = withContext(Dispatchers.IO) {
        runCatching {
            val api = resolveApi(scraperId) ?: error("Extension not loaded")
            val links = Collections.synchronizedList(mutableListOf<ExtractorLink>())
            val completed = withTimeoutOrNull(30_000L) {
                try {
                    api.loadLinks(
                        data = dataUrl,
                        isCasting = false,
                        subtitleCallback = {},
                        callback = { links.add(it) },
                    )
                } catch (e: Throwable) {
                    Log.w("OmniBridge", "loadLinks error for $scraperId (${api.name}): ${e.javaClass.simpleName}: ${e.message} (partial=${links.size})")
                    false
                }
            }
            if (completed == null) {
                Log.w("OmniBridge", "loadLinks timed out for $scraperId (${api.name}) after 30s (partial=${links.size})")
            }
            val validLinks = links
                .filter { link ->
                    val url = link.url.trim()
                    url.isNotBlank() &&
                        url != "error" &&
                        url != "null" &&
                        (url.startsWith("http://") || url.startsWith("https://"))
                }
                .distinctBy { it.url.trim() }
            if (validLinks.isEmpty()) {
                Log.w("OmniBridge", "loadLinks returned 0 valid links for $scraperId (${api.name}) raw=${links.size}")
            }
            validLinks.map { link ->
                val headers = buildMap {
                    if (link.referer.isNotBlank()) put("Referer", link.referer)
                    putAll(link.headers)
                }
                val qualityLabel = Qualities.getStringByInt(link.quality)
                    .takeIf { it.isNotBlank() && !it.equals("Unknown", ignoreCase = true) }
                    .orEmpty()
                OmniStreamLink(
                    name = link.name.ifBlank { api.name },
                    source = link.source.ifBlank { api.name },
                    url = link.url.trim(),
                    quality = qualityLabel,
                    headers = headers,
                )
            }
        }
    }

    private fun SearchResponse.toOmniItem(scraperId: String): OmniMediaItem {
        val yearVal = when (this) {
            is MovieSearchResponse -> year
            is TvSeriesSearchResponse -> year
            is AnimeSearchResponse -> year
            else -> null
        }
        return OmniMediaItem(
            scraperId = scraperId,
            title = name,
            url = url,
            posterUrl = posterUrl,
            type = type?.name?.lowercase() ?: "movie",
            year = yearVal,
            quality = quality?.name,
        )
    }
}
