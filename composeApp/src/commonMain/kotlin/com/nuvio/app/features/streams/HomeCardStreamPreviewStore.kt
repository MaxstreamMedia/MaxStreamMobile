package com.nuvio.app.features.streams

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * In-memory preview store for Home/Hero/Omni cards (ready for Step 7 UI wiring).
 *
 * Strictly obeys the approved prefetch policy:
 * - Home cards read Tier 0 / cached entries only (zero addon scraping on scroll).
 * - Tier 1 probing runs only for Hero/focused cards or already-cached direct HTTP/HLS URLs,
 *   and is automatically skipped on metered/cellular networks.
 */
object HomeCardStreamPreviewStore {
    private val _previews = MutableStateFlow<Map<String, CardStreamPreview>>(emptyMap())
    val previews: StateFlow<Map<String, CardStreamPreview>> = _previews.asStateFlow()

    /**
     * Tier 0 + cached link lookup only (safe to call from settled viewport effects with 0 scraping).
     */
    fun loadCachedPreview(
        contentKey: String,
        runtimeText: String? = null,
        maxCacheAgeMs: Long = 6L * 60L * 60L * 1000L,
        rankingContext: StreamRankingContext? = null,
    ): CardStreamPreview? {
        val cached = StreamLinkCacheRepository.getValid(contentKey, maxCacheAgeMs) ?: return null
        val stream = cached.toPreviewStreamItem()
        val runtimeSeconds = StreamMetadataParser.parseRuntimeSeconds(runtimeText)
        val meta = StreamMetadataParser.parse(stream, runtimeSeconds)
        val ctx = rankingContext ?: StreamRankingContext()
        val score = StreamCompatibilityRanker.score(stream.copy(techMeta = meta), ctx, runtimeSeconds)
        val preview = CardStreamPreview(
            contentKey = contentKey,
            bestStreamUrl = stream.playableDirectUrl,
            metadata = meta,
            score = score,
            badgeLine = meta.toCardPreviewLine(),
            updatedAtMs = ctx.nowMs,
        )
        _previews.update { it + (contentKey to preview) }
        return preview
    }

    /**
     * Runs a bounded Tier 1 lightweight probe ONLY for Hero/focused cards with an
     * already-cached HTTP/HLS URL. Automatically skips on metered/cellular networks.
     */
    suspend fun probeCachedHeroOrFocusedCard(
        contentKey: String,
        runtimeText: String? = null,
        maxCacheAgeMs: Long = 6L * 60L * 60L * 1000L,
        worker: StreamMetadataProbeWorker = StreamMetadataProbeWorker.shared,
        rankingContext: StreamRankingContext? = null,
    ): CardStreamPreview? {
        val cached = StreamLinkCacheRepository.getValid(contentKey, maxCacheAgeMs) ?: return null
        val stream = cached.toPreviewStreamItem()
        val url = stream.playableDirectUrl ?: return loadCachedPreview(contentKey, runtimeText, maxCacheAgeMs, rankingContext)
        val runtimeSeconds = StreamMetadataParser.parseRuntimeSeconds(runtimeText)
        val baseline = StreamMetadataParser.parse(stream, runtimeSeconds)
        val ctx = rankingContext ?: StreamRankingContext()
        val finalMeta = if (ctx.network.shouldAllowTier1ProbeByDefault) {
            worker.probeSingle(
                url = url,
                headers = cached.requestHeaders,
                baseline = baseline,
                runtimeSeconds = runtimeSeconds,
                isMetered = false,
            )
        } else {
            worker.getCached(url)?.let { baseline.mergeWith(it) } ?: baseline
        }
        val enriched = stream.copy(techMeta = finalMeta)
        val score = StreamCompatibilityRanker.score(enriched, ctx, runtimeSeconds)
        val preview = CardStreamPreview(
            contentKey = contentKey,
            bestStreamUrl = url,
            metadata = finalMeta,
            score = score,
            badgeLine = finalMeta.toCardPreviewLine(),
            updatedAtMs = ctx.nowMs,
        )
        _previews.update { it + (contentKey to preview) }
        return preview
    }

    fun clear() {
        _previews.value = emptyMap()
    }

    private fun CachedStreamLink.toPreviewStreamItem(): StreamItem =
        StreamItem(
            name = streamName,
            title = releaseTitle ?: filename ?: streamName,
            description = streamDescription,
            url = url.takeIf { it.isNotBlank() },
            infoHash = infoHash,
            fileIdx = fileIdx,
            sources = sources,
            addonName = addonName,
            addonId = addonId,
            addonLogo = addonLogo,
            streamType = streamType,
            behaviorHints = StreamBehaviorHints(
                bingeGroup = bingeGroup,
                videoHash = videoHash,
                videoSize = videoSize,
                filename = filename,
                proxyHeaders = if (requestHeaders.isNotEmpty() || responseHeaders.isNotEmpty()) {
                    StreamProxyHeaders(
                        request = requestHeaders.takeIf { it.isNotEmpty() },
                        response = responseHeaders.takeIf { it.isNotEmpty() },
                    )
                } else {
                    null
                },
                clearKeys = clearKeys,
            ),
        )
}
