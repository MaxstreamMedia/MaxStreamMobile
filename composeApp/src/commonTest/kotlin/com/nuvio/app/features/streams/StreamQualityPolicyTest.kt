package com.nuvio.app.features.streams

import com.nuvio.app.AppScreenTab
import com.nuvio.app.orderedPrimaryTabs
import com.nuvio.app.resolveLandingTab
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class StreamQualityPolicyTest {

    private fun stream(
        title: String,
        name: String = "1080p",
        url: String? = "https://example.com/${title.hashCode()}.mp4",
        infoHash: String? = null,
        addonName: String = "ProviderA",
        addonId: String = "provider_a",
    ) = StreamItem(
        name = name,
        title = title,
        url = url,
        infoHash = infoHash,
        addonName = addonName,
        addonId = addonId,
    )

    @Test
    fun `landing tab swaps to omni when available and falls back to home when unavailable`() {
        assertEquals(AppScreenTab.Omni, resolveLandingTab(AppScreenTab.Home, omniAvailable = true))
        assertEquals(AppScreenTab.Home, resolveLandingTab(AppScreenTab.Home, omniAvailable = false))
        assertEquals(AppScreenTab.Home, resolveLandingTab(AppScreenTab.Omni, omniAvailable = false))
        assertEquals(AppScreenTab.Search, resolveLandingTab(AppScreenTab.Search, omniAvailable = true))
        assertEquals(
            listOf(AppScreenTab.Omni, AppScreenTab.Search, AppScreenTab.Home, AppScreenTab.Library, AppScreenTab.Settings),
            orderedPrimaryTabs(omniAvailable = true),
        )
        assertEquals(
            listOf(AppScreenTab.Home, AppScreenTab.Search, AppScreenTab.Library, AppScreenTab.Settings),
            orderedPrimaryTabs(omniAvailable = false),
        )
    }

    @Test
    fun `default preferred audio codes are hindi then english`() {
        assertEquals(listOf("hi", "en"), resolvePreferredAudioCodes(null, null))
        assertEquals(listOf("hi", "en"), resolvePreferredAudioCodes("", "  "))
        assertEquals(listOf("ta", "en"), resolvePreferredAudioCodes("ta", "en"))
    }

    @Test
    fun `detects 4k quality tiers accurately`() {
        assertTrue(isFourKStream(stream(title = "Movie 2160p HDR", name = "4K")))
        assertTrue(isFourKStream(stream(title = "Movie UHD Remux", name = "Stream")))
        assertFalse(isFourKStream(stream(title = "Movie 1080p BluRay", name = "1080p")))
        assertEquals(StreamQualityTier.UHD_4K, detectStreamQualityTier(stream("Test 2160p", "Stream")))
        assertEquals(StreamQualityTier.FHD_1080P, detectStreamQualityTier(stream("Test 1080p", "Stream")))
        assertEquals(StreamQualityTier.HD_720P, detectStreamQualityTier(stream("Test 720p", "Stream")))
        assertEquals(StreamQualityTier.SD, detectStreamQualityTier(stream("Test 480p", "Stream")))
    }

    @Test
    fun `smartphone caps 4k when 1080p exists and falls back when only 4k exists`() {
        val mixed = listOf(
            AddonStreamGroup(
                addonId = "a",
                addonName = "A",
                streams = listOf(
                    stream(title = "Hindi 4K UHD", name = "2160p"),
                    stream(title = "Hindi 1080p", name = "1080p"),
                ),
            ),
        )
        val phoneMixed = curateStreamGroups(mixed, null, null, null, allowFourK = false, expanded = true)
        assertFalse(phoneMixed.onlyFourKFallback)
        assertEquals(1, phoneMixed.visibleCount)
        assertFalse(phoneMixed.hasFourKVisible)

        val desktopMixed = curateStreamGroups(mixed, null, null, null, allowFourK = true, expanded = true)
        assertTrue(desktopMixed.hasFourKVisible)
        assertEquals(2, desktopMixed.visibleCount)

        val onlyFourK = listOf(
            AddonStreamGroup(
                addonId = "a",
                addonName = "A",
                streams = listOf(stream(title = "Only 2160p", name = "4K")),
            ),
        )
        val fallback = curateStreamGroups(onlyFourK, null, null, null, allowFourK = false, expanded = true)
        assertTrue(fallback.onlyFourKFallback)
        assertTrue(fallback.hasFourKVisible)
        assertEquals(1, fallback.visibleCount)
    }

    @Test
    fun `curated view deduplicates caps links and expands to show all`() {
        val many = (1..10).map { i ->
            stream(
                title = "Hindi Stream $i",
                name = if (i % 2 == 0) "1080p" else "720p",
                url = "https://example.com/s$i.mp4",
            )
        } + stream(
            title = "Duplicate Hindi Stream 1",
            name = "1080p",
            url = "https://example.com/s1.mp4",
        )
        val groups = listOf(AddonStreamGroup(addonId = "a", addonName = "A", streams = many))
        val curated = curateStreamGroups(groups, null, null, null, allowFourK = false, expanded = false)
        assertEquals(10, curated.totalAvailableCount)
        assertEquals(2, curated.visibleCount)
        assertEquals(8, curated.hiddenCount)

        val expanded = curateStreamGroups(groups, null, null, null, allowFourK = false, expanded = true)
        assertEquals(10, expanded.visibleCount)
        assertEquals(0, expanded.hiddenCount)
    }

    @Test
    fun `fast link aware fallback keeps playable stream when only p2p matches preferred language`() {
        val groups = listOf(
            AddonStreamGroup(
                addonId = "a",
                addonName = "Torrentio",
                streams = listOf(
                    stream(title = "Movie Hindi Torrent", name = "1080p", url = null, infoHash = "abcdef1234567890"),
                    stream(title = "Movie Direct HTTP", name = "1080p", url = "https://cdn.example.com/movie.mp4"),
                ),
            ),
        )
        val result = curateStreamGroups(groups, null, "hi", null, allowFourK = true, expanded = true)
        assertEquals(2, result.visibleCount)
        assertEquals("https://cdn.example.com/movie.mp4", result.groups.first().streams.first().url)
    }
}
