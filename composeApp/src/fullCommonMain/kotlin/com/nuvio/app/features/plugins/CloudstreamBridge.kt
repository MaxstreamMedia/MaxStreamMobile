package com.nuvio.app.features.plugins

internal const val CLOUDSTREAM_CODE_PREFIX = "__CLOUDSTREAM__:"

internal fun PluginScraper.isCloudstreamExtension(): Boolean =
    filename.endsWith(".cs3", ignoreCase = true) ||
        code.startsWith(CLOUDSTREAM_CODE_PREFIX)

expect object CloudstreamBridge {
    val isSupported: Boolean

    suspend fun tryFetchRepository(
        manifestUrl: String,
        previousScrapers: Map<String, PluginScraper>,
    ): Pair<PluginRepositoryItem, List<PluginScraper>>?

    suspend fun executeExtension(
        scraper: PluginScraper,
        tmdbId: String,
        mediaType: String,
        season: Int?,
        episode: Int?,
    ): List<PluginRuntimeResult>

    fun clearAllExtensions()
}
