package com.nuvio.app.features.plugins

actual object CloudstreamBridge {
    actual val isSupported: Boolean = false

    actual suspend fun tryFetchRepository(
        manifestUrl: String,
        previousScrapers: Map<String, PluginScraper>,
    ): Pair<PluginRepositoryItem, List<PluginScraper>>? = null

    actual suspend fun executeExtension(
        scraper: PluginScraper,
        tmdbId: String,
        mediaType: String,
        season: Int?,
        episode: Int?,
    ): List<PluginRuntimeResult> = emptyList()

    actual fun clearAllExtensions() = Unit
}
