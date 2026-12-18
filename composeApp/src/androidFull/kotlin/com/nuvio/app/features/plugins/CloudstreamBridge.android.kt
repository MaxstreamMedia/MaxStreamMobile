package com.nuvio.app.features.plugins

import com.nuvio.app.features.omni.OmniSourceOverridesRepository
import com.nuvio.app.features.plugins.cloudstream.ExternalExtensionLoader
import com.nuvio.app.features.plugins.cloudstream.ExternalExtensionRunner
import com.nuvio.app.features.plugins.cloudstream.ExternalRepoParser
import com.nuvio.app.features.plugins.cloudstream.toNuvioType
import com.nuvio.app.features.plugins.cloudstream.tvTypeFromString
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope

internal object CloudstreamBridge {
    val isSupported: Boolean = true

    suspend fun tryFetchRepository(
        manifestUrl: String,
        previousScrapers: Map<String, PluginScraper>,
    ): Pair<PluginRepositoryItem, List<PluginScraper>>? {
        val parsed = ExternalRepoParser.tryParse(manifestUrl) ?: return null
        OmniSourceOverridesRepository.refresh()
        val allowedPlugins = parsed.plugins.filter { entry ->
            OmniSourceOverridesRepository.isAllowed(
                scraperId = entry.internalName,
                name = entry.name,
                repoUrl = manifestUrl,
            )
        }

        val scrapers = coroutineScope {
            allowedPlugins.map { entry ->
                async {
                    val scraperId = "${manifestUrl.lowercase()}:${entry.internalName}"
                    ExternalExtensionLoader.downloadExtension(scraperId, entry.url)

                    val previous = previousScrapers[scraperId]
                    val manifestEnabled = entry.status != 0
                    val enabled = when {
                        !manifestEnabled -> false
                        previous != null -> previous.enabled
                        else -> manifestEnabled
                    }

                    val supportedTypes = entry.tvTypes
                        ?.mapNotNull { tvTypeFromString(it)?.toNuvioType() }
                        ?.distinct()
                        ?.ifEmpty { listOf("movie", "series") }
                        ?: listOf("movie", "series")

                    val rawFileName = entry.url.substringBefore('?').substringAfterLast('/')
                    val filename = if (rawFileName.endsWith(".cs3", ignoreCase = true)) {
                        rawFileName
                    } else {
                        "${entry.internalName}.cs3"
                    }

                    PluginScraper(
                        id = scraperId,
                        repositoryUrl = manifestUrl,
                        name = entry.name,
                        description = entry.description.orEmpty(),
                        version = entry.version.toString(),
                        filename = filename,
                        supportedTypes = supportedTypes,
                        enabled = enabled,
                        manifestEnabled = manifestEnabled,
                        hasSettings = false,
                        logo = entry.iconUrl,
                        contentLanguage = entry.language?.takeIf { it.isNotBlank() }?.let(::listOf) ?: emptyList(),
                        formats = null,
                        code = "$CLOUDSTREAM_CODE_PREFIX${entry.url}",
                    )
                }
            }.awaitAll()
        }

        val repo = PluginRepositoryItem(
            manifestUrl = manifestUrl,
            name = parsed.name,
            description = parsed.description,
            version = "1.0",
            scraperCount = scrapers.size,
            lastUpdated = System.currentTimeMillis(),
            isRefreshing = false,
            errorMessage = null,
        )
        return repo to scrapers
    }

    suspend fun executeExtension(
        scraper: PluginScraper,
        tmdbId: String,
        mediaType: String,
        season: Int?,
        episode: Int?,
        fallbackTitle: String? = null,
        fallbackYear: Int? = null,
    ): List<PluginRuntimeResult> {
        if (!ExternalExtensionLoader.hasExtensionFile(scraper.id) &&
            scraper.code.startsWith(CLOUDSTREAM_CODE_PREFIX)
        ) {
            val downloadUrl = scraper.code.removePrefix(CLOUDSTREAM_CODE_PREFIX).trim()
            if (downloadUrl.isNotBlank()) {
                ExternalExtensionLoader.downloadExtension(scraper.id, downloadUrl)
            }
        }
        return ExternalExtensionRunner.execute(
            scraperId = scraper.id,
            tmdbId = tmdbId,
            mediaType = mediaType,
            season = season,
            episode = episode,
            fallbackTitle = fallbackTitle,
            fallbackYear = fallbackYear,
        )
    }

    fun clearAllExtensions() {
        ExternalExtensionLoader.clearAll()
    }
}
