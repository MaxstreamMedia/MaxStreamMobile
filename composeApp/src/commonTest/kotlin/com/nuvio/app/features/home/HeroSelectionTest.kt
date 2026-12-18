package com.nuvio.app.features.home

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class HeroSelectionTest {
    private fun def(addon: String, title: String, catalogId: String = "cat"): HomeCatalogDefinition =
        HomeCatalogDefinition(
            key = "$addon:$catalogId",
            defaultTitle = title,
            catalogName = title,
            addonName = addon,
            manifestUrl = "https://example.com/$addon/manifest.json",
            type = "movie",
            catalogId = catalogId,
            supportsPagination = false,
            descriptorSignature = "sig",
        )

    private fun item(
        id: String,
        year: String,
        language: String? = null,
        rating: String = "7.5",
    ): MetaPreview = MetaPreview(
        id = id,
        type = "movie",
        name = "Title $id",
        releaseInfo = year,
        imdbRating = rating,
        language = language,
    )

    @Test
    fun excludesWatchedItemsAndMixesIndianGlobalRecentAndClassic() {
        val indianDef = def("IndiaStreams", "Hindi Movies")
        val globalDef = def("Cinemeta", "Popular")
        val candidates = listOf(
            HeroCandidate(item("in_recent_1", "2026", "hi"), indianDef),
            HeroCandidate(item("in_recent_watched", "2025", "hi"), indianDef),
            HeroCandidate(item("in_classic_1", "2012", "hi", "8.4"), indianDef),
            HeroCandidate(item("gl_recent_1", "2025", "en"), globalDef),
            HeroCandidate(item("gl_classic_1", "2008", "en", "9.0"), globalDef),
        )

        val result = selectRandomizedMixedHeroItems(
            candidates = candidates,
            watchedKeys = setOf("movie:in_recent_watched"),
            currentYear = 2026,
            limit = 4,
            random = Random(42L),
        )

        val ids = result.map { it.id }.toSet()
        assertEquals(4, result.size)
        assertFalse("in_recent_watched" in ids)
        assertTrue("in_recent_1" in ids)
        assertTrue("in_classic_1" in ids)
        assertTrue("gl_recent_1" in ids)
        assertTrue("gl_classic_1" in ids)
    }

    @Test
    fun fallsBackToWatchedPoolWhenAllCandidatesAreWatched() {
        val globalDef = def("Cinemeta", "Popular")
        val candidates = listOf(
            HeroCandidate(item("m1", "2025", "en"), globalDef),
            HeroCandidate(item("m2", "2024", "en"), globalDef),
        )

        val result = selectRandomizedMixedHeroItems(
            candidates = candidates,
            watchedKeys = setOf("movie:m1", "movie:m2"),
            currentYear = 2026,
            limit = 2,
            random = Random(7L),
        )

        assertEquals(2, result.size)
    }
}
