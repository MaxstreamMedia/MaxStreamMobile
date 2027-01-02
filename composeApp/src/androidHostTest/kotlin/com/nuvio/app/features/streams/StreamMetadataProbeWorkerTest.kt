package com.nuvio.app.features.streams

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class StreamMetadataProbeWorkerTest {

    @Test
    fun singleFlightDedupAndTtlCacheAvoidDuplicateProbes() = runBlocking {
        val calls = AtomicInteger(0)
        var now = 10_000L
        val worker = StreamMetadataProbeWorker(
            fetcher = { url, _, _, _ ->
                calls.incrementAndGet()
                delay(50L)
                StreamProbeResult(
                    metadata = StreamTechMetadata(
                        qualityTier = StreamQualityTier.FHD_1080P,
                        height = 1080,
                        videoCodec = StreamVideoCodec.HEVC,
                        audioLanguages = listOf("hi", "en"),
                        estimatedBitrateMbps = 4.5,
                        probeSource = StreamProbeSource.RANGE_MKV,
                        probedAtMs = now,
                    ),
                    httpStatus = 206,
                    measuredBytes = 128 * 1024L,
                    elapsedMs = 100L,
                )
            },
            networkSnapshotProvider = {
                NetworkBandwidthSnapshot(transport = NetworkTransportKind.WIFI, isMetered = false, linkDownstreamMbps = 30.0)
            },
            nowMs = { now },
            onThroughputSample = { _, _ -> },
            recordSuccess = { _, _, _, _, _ -> },
            recordFailure = { _, _, _ -> },
        )

        val baseline = StreamTechMetadata(qualityTier = StreamQualityTier.OTHER)
        val results = listOf(
            async { worker.probeSingle("https://cdn.example.com/a.mkv", emptyMap(), baseline) },
            async { worker.probeSingle("https://cdn.example.com/a.mkv", emptyMap(), baseline) },
            async { worker.probeSingle("https://cdn.example.com/a.mkv", emptyMap(), baseline) },
        ).awaitAll()

        assertEquals(1, calls.get())
        assertTrue(results.all { it.estimatedBitrateMbps == 4.5 && it.probeSource == StreamProbeSource.RANGE_MKV })

        // Within TTL -> still cached
        now += 60_000L
        worker.probeSingle("https://cdn.example.com/a.mkv", emptyMap(), baseline)
        assertEquals(1, calls.get())

        // Past 30 min TTL -> re-probes
        now += StreamMetadataProbeWorker.SUCCESS_TTL_MS
        worker.probeSingle("https://cdn.example.com/a.mkv", emptyMap(), baseline)
        assertEquals(2, calls.get())
    }

    @Test
    fun skipsTier1ProbingOnMeteredNetworkAndCapsAtThreeCandidates() = runBlocking {
        val calls = AtomicInteger(0)
        var metered = true
        val worker = StreamMetadataProbeWorker(
            fetcher = { _, _, _, _ ->
                calls.incrementAndGet()
                StreamProbeResult(
                    metadata = StreamTechMetadata(
                        qualityTier = StreamQualityTier.FHD_1080P,
                        height = 1080,
                        estimatedBitrateMbps = 5.0,
                        probeSource = StreamProbeSource.HTTP_HEADER,
                    ),
                    httpStatus = 206,
                )
            },
            networkSnapshotProvider = {
                NetworkBandwidthSnapshot(
                    transport = if (metered) NetworkTransportKind.CELLULAR else NetworkTransportKind.WIFI,
                    isMetered = metered,
                )
            },
            nowMs = { 1_000L },
            onThroughputSample = { _, _ -> },
            recordSuccess = { _, _, _, _, _ -> },
            recordFailure = { _, _, _ -> },
        )

        val candidates = (1..6).map { i ->
            StreamItem(
                name = "1080p",
                title = "Movie.1080p.Hindi.mkv",
                url = "https://cdn.example.com/file$i.mkv",
                addonName = "Addon",
                addonId = "addon:test",
            )
        }

        // Metered -> 0 probes
        worker.enrichTopCandidates(candidates, runtimeSeconds = 7200L)
        assertEquals(0, calls.get())

        // Unmetered -> capped at 3 probes
        metered = false
        val enriched = worker.enrichTopCandidates(candidates, runtimeSeconds = 7200L, maxCandidates = 5)
        assertEquals(3, calls.get())
        assertEquals(StreamProbeSource.HTTP_HEADER, enriched[0].techMeta?.probeSource)
        assertEquals(StreamProbeSource.TAG_ONLY, enriched[3].techMeta?.probeSource)
    }
}
