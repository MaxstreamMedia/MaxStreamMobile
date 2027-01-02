package com.nuvio.app.features.streams

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit

/**
 * Tier 1 bounded background metadata probe worker:
 * - Single-flight deduplication by canonical URL
 * - TTL LRU cache (30 min success / 5 min failure, max 300 entries)
 * - Concurrency cap (max 2 unmetered, 1 metered)
 * - Metered guard (skips Tier 1 automatically on metered/cellular unless overridden)
 * - Hard cap of 1..3 top HTTP candidates per title
 */
class StreamMetadataProbeWorker(
    private val fetcher: suspend (
        url: String,
        headers: Map<String, String>,
        containerHint: StreamContainer,
        runtimeSeconds: Long?,
    ) -> StreamProbeResult = StreamPlatformCapabilities::fetchLightweightProbe,
    private val networkSnapshotProvider: () -> NetworkBandwidthSnapshot = NetworkBandwidthMonitor::current,
    private val nowMs: () -> Long = ::epochMs,
    private val onThroughputSample: (bytes: Long, elapsedMs: Long) -> Unit = NetworkBandwidthMonitor::recordThroughputSample,
    private val recordSuccess: (url: String, status: Int?, startupMs: Long?, mbps: Double?, nowMs: Long) -> Unit =
        { url, status, startupMs, mbps, now -> StreamHealthStore.recordSuccess(url, status, startupMs, mbps, now) },
    private val recordFailure: (url: String, status: Int?, nowMs: Long) -> Unit =
        { url, status, now -> StreamHealthStore.recordFailure(url, status, now) },
) {
    private data class CacheEntry(
        val metadata: StreamTechMetadata,
        val expiresAtMs: Long,
        val isSuccess: Boolean,
    )

    private val mutex = Mutex()
    private val cache = LinkedHashMap<String, CacheEntry>()
    private val inFlight = LinkedHashMap<String, Deferred<StreamTechMetadata>>()
    private val unmeteredSemaphore = Semaphore(MAX_CONCURRENT_UNMETERED)
    private val meteredSemaphore = Semaphore(MAX_CONCURRENT_METERED)

    suspend fun getCached(url: String): StreamTechMetadata? {
        val key = canonicalKey(url) ?: return null
        val now = nowMs()
        return mutex.withLock {
            val entry = cache[key] ?: return@withLock null
            if (entry.expiresAtMs <= now) {
                cache.remove(key)
                return@withLock null
            }
            entry.metadata
        }
    }

    /**
     * Probes at most [maxCandidates] (clamped to 1..3) direct HTTP/HLS candidates
     * and returns each candidate enriched with merged Tier 1 metadata.
     * On metered/cellular networks, returns Tier 0 metadata untouched when [allowOnMetered] is false.
     */
    suspend fun enrichTopCandidates(
        streams: List<StreamItem>,
        runtimeSeconds: Long? = null,
        maxCandidates: Int = DEFAULT_MAX_PROBE_CANDIDATES,
        allowOnMetered: Boolean = false,
    ): List<StreamItem> = coroutineScope {
        val network = networkSnapshotProvider()
        val tier0 = streams.map { stream ->
            if (stream.techMeta != null) stream
            else stream.copy(techMeta = StreamMetadataParser.parse(stream, runtimeSeconds))
        }
        val canProbe = allowOnMetered || network.shouldAllowTier1ProbeByDefault
        if (!canProbe) {
            return@coroutineScope tier0.map { item ->
                val cached = item.playableDirectUrl?.let { getCached(it) }
                if (cached != null) item.copy(techMeta = item.techMeta?.mergeWith(cached) ?: cached) else item
            }
        }

        val cap = maxCandidates.coerceIn(1, MAX_PROBE_CANDIDATES)
        val probeIndices = tier0.indices
            .filter { idx ->
                val s = tier0[idx]
                s.playableDirectUrl != null && !s.isTorrentStream && !s.isUsenet
            }
            .take(cap)
            .toSet()

        val probedByIndex = probeIndices.map { idx ->
            async {
                val item = tier0[idx]
                val url = item.playableDirectUrl ?: return@async idx to item
                val baseline = item.techMeta ?: StreamMetadataParser.parse(item, runtimeSeconds)
                val headers = item.behaviorHints.proxyHeaders?.request.orEmpty()
                val enriched = probeSingle(
                    url = url,
                    headers = headers,
                    baseline = baseline,
                    runtimeSeconds = runtimeSeconds,
                    isMetered = network.isMetered || network.transport == NetworkTransportKind.CELLULAR,
                )
                idx to item.copy(techMeta = enriched)
            }
        }.awaitAll().toMap()

        tier0.mapIndexed { idx, item -> probedByIndex[idx] ?: item }
    }

    suspend fun probeSingle(
        url: String,
        headers: Map<String, String>,
        baseline: StreamTechMetadata,
        runtimeSeconds: Long? = null,
        isMetered: Boolean = false,
    ): StreamTechMetadata {
        val key = canonicalKey(url) ?: return baseline
        val now = nowMs()
        mutex.withLock {
            val cached = cache[key]
            if (cached != null && cached.expiresAtMs > now) {
                return baseline.mergeWith(cached.metadata)
            } else if (cached != null) {
                cache.remove(key)
            }
        }

        val result = coroutineScope {
            val deferred = mutex.withLock {
                inFlight[key]?.let { return@withLock it }
                val started = async {
                    executeProbe(key, url, headers, baseline, runtimeSeconds, isMetered)
                }
                inFlight[key] = started
                started
            }
            try {
                deferred.await()
            } finally {
                mutex.withLock {
                    if (inFlight[key] === deferred) inFlight.remove(key)
                }
            }
        }
        return baseline.mergeWith(result)
    }

    private suspend fun executeProbe(
        key: String,
        url: String,
        headers: Map<String, String>,
        baseline: StreamTechMetadata,
        runtimeSeconds: Long?,
        isMetered: Boolean,
    ): StreamTechMetadata {
        val semaphore = if (isMetered) meteredSemaphore else unmeteredSemaphore
        val probeResult = try {
            semaphore.withPermit {
                fetcher(url, headers, baseline.container, runtimeSeconds)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Throwable) {
            StreamProbeResult(failureReason = "exception")
        }

        val finishedAt = nowMs()
        val probedMeta = probeResult.metadata
        val sampleMbps = if (probeResult.measuredBytes >= 32L * 1024L && probeResult.elapsedMs >= 40L) {
            (probeResult.measuredBytes.toDouble() * 8.0) / (probeResult.elapsedMs.toDouble() * 1_000.0)
        } else {
            null
        }
        if (sampleMbps != null) {
            onThroughputSample(probeResult.measuredBytes, probeResult.elapsedMs)
        }

        val entry = if (probedMeta != null) {
            recordSuccess(url, probeResult.httpStatus, probeResult.elapsedMs, sampleMbps, finishedAt)
            CacheEntry(
                metadata = probedMeta,
                expiresAtMs = finishedAt + SUCCESS_TTL_MS,
                isSuccess = true,
            )
        } else {
            if (probeResult.httpStatus != null || probeResult.failureReason == "timeout") {
                recordFailure(url, probeResult.httpStatus, finishedAt)
            }
            CacheEntry(
                metadata = baseline,
                expiresAtMs = finishedAt + FAILURE_TTL_MS,
                isSuccess = false,
            )
        }

        mutex.withLock {
            cache[key] = entry
            while (cache.size > MAX_CACHE_ENTRIES) {
                val oldestKey = cache.entries.firstOrNull()?.key ?: break
                cache.remove(oldestKey)
            }
        }
        return entry.metadata
    }

    internal suspend fun clearCache() = mutex.withLock {
        cache.clear()
        inFlight.clear()
    }

    private fun canonicalKey(url: String): String? {
        val trimmed = url.trim()
        if (!trimmed.startsWith("http://", ignoreCase = true) && !trimmed.startsWith("https://", ignoreCase = true)) {
            return null
        }
        return trimmed.substringBefore('#')
    }

    companion object {
        const val DEFAULT_MAX_PROBE_CANDIDATES = 3
        const val MAX_PROBE_CANDIDATES = 3
        const val MAX_CONCURRENT_UNMETERED = 2
        const val MAX_CONCURRENT_METERED = 1
        const val SUCCESS_TTL_MS = 30L * 60L * 1000L
        const val FAILURE_TTL_MS = 5L * 60L * 1000L
        const val MAX_CACHE_ENTRIES = 300

        val shared: StreamMetadataProbeWorker by lazy { StreamMetadataProbeWorker() }
    }
}
