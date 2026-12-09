package com.nuvio.app.features.omni

expect object OmniBridge {
    val isSupported: Boolean
    suspend fun listProviders(): List<OmniProviderInfo>
    suspend fun loadHome(scraperId: String): Result<List<OmniCatalogRow>>
    suspend fun search(scraperId: String, query: String): Result<List<OmniMediaItem>>
    suspend fun loadDetail(scraperId: String, url: String): Result<OmniMediaDetail>
    suspend fun loadLinks(scraperId: String, dataUrl: String): Result<List<OmniStreamLink>>
}
