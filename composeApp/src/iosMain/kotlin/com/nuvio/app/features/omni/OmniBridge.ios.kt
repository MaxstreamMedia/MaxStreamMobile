package com.nuvio.app.features.omni

actual object OmniBridge {
    actual val isSupported: Boolean = false
    actual suspend fun listProviders(): List<OmniProviderInfo> = emptyList()
    actual suspend fun loadHome(scraperId: String): Result<List<OmniCatalogRow>> =
        Result.failure(UnsupportedOperationException("Cloudstream Omni is currently Android full-build only"))
    actual suspend fun search(scraperId: String, query: String): Result<List<OmniMediaItem>> =
        Result.failure(UnsupportedOperationException("Cloudstream Omni is currently Android full-build only"))
    actual suspend fun loadDetail(scraperId: String, url: String): Result<OmniMediaDetail> =
        Result.failure(UnsupportedOperationException("Cloudstream Omni is currently Android full-build only"))
    actual suspend fun loadLinks(scraperId: String, dataUrl: String): Result<List<OmniStreamLink>> =
        Result.failure(UnsupportedOperationException("Cloudstream Omni is currently Android full-build only"))
}
