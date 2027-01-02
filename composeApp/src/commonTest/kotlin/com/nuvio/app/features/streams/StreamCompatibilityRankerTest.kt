package com.nuvio.app.features.streams

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class StreamCompatibilityRankerTest {

    @Test
    fun prefersHindi1080pWithinBandwidthOverHeavy4kOnMeteredCellular() {
        val heavy4k = StreamItem(
            name = "4K Remux",
            title = "Movie.2026.2160p.HEVC.HDR10.English.40GB.mkv",
            url = "https://cdn.example.com/4k.mkv",
            addonName = "AddonA",
            addonId = "addon:a",
            behaviorHints = StreamBehaviorHints(videoSize = 40_000_000_000L),
        )
        val hindi1080 = StreamItem(
            name = "1080p",
            title = "Movie.2026.1080p.HEVC.Hindi.3.6GB.mkv",
            url = "https://cdn.example.com/1080-hi.mkv",
            addonName = "AddonA",
            addonId = "addon:a",
            behaviorHints = StreamBehaviorHints(videoSize = 3_600_000_000L),
        )
        val ctx = StreamRankingContext(
            preferredAudioCode = "hi",
            secondaryAudioCode = "en",
            allowFourK = true,
            network = NetworkBandwidthSnapshot(
                transport = NetworkTransportKind.CELLULAR,
                isMetered = true,
                linkDownstreamMbps = 10.0,
            ),
            codecProfile = DeviceCodecProfile(
                hwVideoCodecs = setOf(StreamVideoCodec.H264, StreamVideoCodec.HEVC),
                supports4kVideo = true,
            ),
            nowMs = 10_000L,
            healthLookup = { null },
            hostHealthLookup = { null },
            isQuarantinedLookup = { _, _ -> false },
        )

        val ranked = StreamCompatibilityRanker.rank(listOf(heavy4k, hindi1080), ctx, runtimeSeconds = 7200L)
        assertEquals(hindi1080.url, ranked.first().url)
        assertNotNull(ranked.last().compatScore?.bandwidthWarning)
    }

    @Test
    fun demotesQuarantinedUrlEvenWhenLanguageAndQualityAreBest() {
        val quarantined = StreamItem(
            name = "1080p",
            title = "Movie.2026.1080p.HEVC.Hindi.3.6GB.mkv",
            url = "https://dead.example.com/hi.mkv",
            addonName = "AddonA",
            addonId = "addon:a",
            behaviorHints = StreamBehaviorHints(videoSize = 3_600_000_000L),
        )
        val working = StreamItem(
            name = "720p",
            title = "Movie.2026.720p.H264.English.1.8GB.mp4",
            url = "https://ok.example.com/en.mp4",
            addonName = "AddonB",
            addonId = "addon:b",
            behaviorHints = StreamBehaviorHints(videoSize = 1_800_000_000L),
        )
        val ctx = StreamRankingContext(
            preferredAudioCode = "hi",
            secondaryAudioCode = "en",
            allowFourK = false,
            network = NetworkBandwidthSnapshot(transport = NetworkTransportKind.WIFI, linkDownstreamMbps = 50.0),
            codecProfile = DeviceCodecProfile(hwVideoCodecs = setOf(StreamVideoCodec.H264, StreamVideoCodec.HEVC)),
            nowMs = 5_000L,
            healthLookup = { url ->
                if (url == working.url) StreamHealthRecord(key = url, successCount = 3, lastUpdatedMs = 4_000L) else null
            },
            hostHealthLookup = { null },
            isQuarantinedLookup = { url, _ -> url == quarantined.url },
        )

        val ranked = StreamCompatibilityRanker.rank(listOf(quarantined, working), ctx, runtimeSeconds = 7200L)
        assertEquals(working.url, ranked.first().url)
        assertTrue(ranked.last().compatScore?.isQuarantined == true)
        assertFalse(ranked.first().compatScore?.isQuarantined == true)
    }

    @Test
    fun penalizesUnsupportedCodecAndMissingDolbyVision() {
        val av1Dv = StreamItem(
            name = "1080p DV",
            title = "Movie.2026.1080p.AV1.DV.Hindi.3GB.mkv",
            url = "https://cdn.example.com/av1-dv.mkv",
            addonName = "AddonA",
            addonId = "addon:a",
        )
        val hevcSdr = StreamItem(
            name = "1080p",
            title = "Movie.2026.1080p.HEVC.Hindi.3GB.mkv",
            url = "https://cdn.example.com/hevc.mkv",
            addonName = "AddonA",
            addonId = "addon:a",
        )
        val ctx = StreamRankingContext(
            preferredAudioCode = "hi",
            network = NetworkBandwidthSnapshot(transport = NetworkTransportKind.WIFI, linkDownstreamMbps = 40.0),
            codecProfile = DeviceCodecProfile(
                hwVideoCodecs = setOf(StreamVideoCodec.H264, StreamVideoCodec.HEVC),
                swVideoCodecs = emptySet(),
                supportsDolbyVision = false,
            ),
            nowMs = 1_000L,
            healthLookup = { null },
            hostHealthLookup = { null },
            isQuarantinedLookup = { _, _ -> false },
        )

        val ranked = StreamCompatibilityRanker.rank(listOf(av1Dv, hevcSdr), ctx, runtimeSeconds = 7200L)
        assertEquals(hevcSdr.url, ranked.first().url)
        assertNotNull(ranked.last().compatScore?.codecWarning)
    }

    @Test
    fun curateStreamGroupsAcceptsRankingContext() {
        val bad = StreamItem(
            name = "1080p",
            title = "Movie.2026.1080p.AV1.Hindi.mkv",
            url = "https://bad.example.com/1.mkv",
            addonName = "AddonA",
            addonId = "addon:a",
        )
        val good = StreamItem(
            name = "1080p",
            title = "Movie.2026.1080p.HEVC.Hindi.mkv",
            url = "https://good.example.com/2.mkv",
            addonName = "AddonA",
            addonId = "addon:a",
        )
        val ctx = StreamRankingContext(
            preferredAudioCode = "hi",
            network = NetworkBandwidthSnapshot(transport = NetworkTransportKind.WIFI, linkDownstreamMbps = 40.0),
            codecProfile = DeviceCodecProfile(hwVideoCodecs = setOf(StreamVideoCodec.HEVC)),
            nowMs = 1_000L,
            healthLookup = { null },
            hostHealthLookup = { null },
            isQuarantinedLookup = { _, _ -> false },
        )
        val result = curateStreamGroups(
            groups = listOf(AddonStreamGroup(addonName = "AddonA", addonId = "addon:a", streams = listOf(bad, good))),
            selectedLanguage = null,
            preferredAudioCode = "hi",
            secondaryAudioCode = "en",
            allowFourK = true,
            expanded = true,
            rankingContext = ctx,
        )
        assertEquals(good.url, result.groups.first().streams.first().url)
    }
}
