package com.nuvio.app.features.plugins

internal object CloudstreamBridge {
    val isSupported: Boolean = false

    suspend fun tryFetchRepository(
        manifestUrl: String,
        previousScrapers: Map<String, PluginScraper>,
    ): Pair<PluginRepositoryItem, List<PluginScraper>>? = null

    suspend fun executeExtension(
        scraper: PluginScraper,
        tmdbId: String,
        mediaType: String,
        season: Int?,
        episode: Int?,
        fallbackTitle: String? = null,
        fallbackYear: Int? = null,
    ): List<PluginRuntimeResult> = emptyList()

    fun clearAllExtensions() = Unit
}
