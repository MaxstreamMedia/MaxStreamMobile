package com.nuvio.app.features.omni

data class OmniProviderInfo(
    val scraperId: String,
    val name: String,
    val mainUrl: String = "",
    val language: String = "",
    val iconUrl: String? = null,
    val repositoryUrl: String? = null,
)

data class OmniMediaItem(
    val scraperId: String,
    val title: String,
    val url: String,
    val posterUrl: String? = null,
    val type: String = "movie",
    val year: Int? = null,
    val quality: String? = null,
)

data class OmniCatalogRow(
    val title: String,
    val items: List<OmniMediaItem>,
)

data class OmniEpisodeItem(
    val name: String,
    val dataUrl: String,
    val season: Int? = null,
    val episode: Int? = null,
    val posterUrl: String? = null,
)

data class OmniMediaDetail(
    val title: String,
    val url: String,
    val posterUrl: String? = null,
    val plot: String? = null,
    val year: Int? = null,
    val episodes: List<OmniEpisodeItem> = emptyList(),
    val directDataUrl: String? = null,
)

data class OmniStreamLink(
    val name: String,
    val source: String,
    val url: String,
    val quality: String = "",
    val headers: Map<String, String> = emptyMap(),
    val scraperId: String = "",
    val itemUrl: String = "",
)
