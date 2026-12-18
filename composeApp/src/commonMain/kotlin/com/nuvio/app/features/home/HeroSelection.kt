package com.nuvio.app.features.home

import kotlin.random.Random

internal data class HeroCandidate(
    val item: MetaPreview,
    val definition: HomeCatalogDefinition,
)

private val HERO_YEAR_REGEX = Regex("(19|20)\\d{2}")

private val INDIAN_CATALOG_MARKERS = listOf(
    "india",
    "indian",
    "hindi",
    "bollywood",
    "bharat",
    "desicine",
    "mediafusion",
    "indiastreams",
    "tollywood",
    "kollywood",
    "punjabi",
    "marathi",
    "tamil",
    "telugu",
    "malayalam",
)

private val INDIAN_LANGUAGE_MARKERS = setOf(
    "hi", "hin", "hindi",
    "ta", "tam", "tamil",
    "te", "tel", "telugu",
    "ml", "mal", "malayalam",
    "pa", "pan", "punjabi",
    "mr", "mar", "marathi",
    "bn", "ben", "bengali",
    "kn", "kan", "kannada",
)

internal fun isIndianOrHindiCandidate(
    item: MetaPreview,
    addonName: String,
    catalogName: String,
    catalogId: String,
): Boolean {
    val lang = item.language?.trim()?.lowercase().orEmpty()
    if (lang.isNotEmpty()) {
        val tokens = lang.split(',', '/', '|', ' ').map { it.trim() }.filter { it.isNotEmpty() }
        if (tokens.any { it in INDIAN_LANGUAGE_MARKERS }) return true
    }
    if (item.genres.any { g ->
            val gl = g.lowercase()
            gl.contains("bollywood") || gl.contains("indian") || gl.contains("hindi")
        }
    ) {
        return true
    }
    val sourceText = "$addonName $catalogName $catalogId".lowercase()
    return INDIAN_CATALOG_MARKERS.any { marker -> sourceText.contains(marker) }
}

internal fun extractHeroReleaseYear(item: MetaPreview): Int? {
    val raw = item.rawReleaseDate ?: item.releaseInfo ?: return null
    return HERO_YEAR_REGEX.find(raw)?.value?.toIntOrNull()
}

internal fun selectRandomizedMixedHeroItems(
    candidates: List<HeroCandidate>,
    watchedKeys: Set<String>,
    currentYear: Int,
    limit: Int,
    random: Random,
): List<MetaPreview> {
    if (candidates.isEmpty() || limit <= 0) return emptyList()

    val unwatched = if (watchedKeys.isEmpty()) {
        candidates
    } else {
        candidates.filterNot { candidate ->
            val key = candidate.item.stableKey()
            key in watchedKeys || candidate.item.id in watchedKeys
        }.ifEmpty { candidates }
    }

    val recentThresholdYear = currentYear - 2
    val indianRecent = mutableListOf<MetaPreview>()
    val indianClassic = mutableListOf<MetaPreview>()
    val globalRecent = mutableListOf<MetaPreview>()
    val globalClassic = mutableListOf<MetaPreview>()

    for (candidate in unwatched) {
        val item = candidate.item
        val isIndian = isIndianOrHindiCandidate(
            item = item,
            addonName = candidate.definition.addonName,
            catalogName = candidate.definition.defaultTitle,
            catalogId = candidate.definition.catalogId,
        )
        val year = extractHeroReleaseYear(item)
        val isRecent = year != null && year >= recentThresholdYear
        when {
            isIndian && isRecent -> indianRecent += item
            isIndian -> indianClassic += item
            isRecent -> globalRecent += item
            else -> globalClassic += item
        }
    }

    // For classics, bias slightly toward well-rated hits while still randomizing.
    fun List<MetaPreview>.shuffledClassicPool(): MutableList<MetaPreview> {
        val topPool = sortedByDescending { it.imdbRating?.toDoubleOrNull() ?: 0.0 }
            .take((size / 2).coerceAtLeast(limit * 2))
            .shuffled(random)
        val rest = filterNot { it in topPool }.shuffled(random)
        return (topPool + rest).toMutableList()
    }

    val buckets = listOf(
        indianRecent.shuffled(random).toMutableList(),
        globalRecent.shuffled(random).toMutableList(),
        indianClassic.shuffledClassicPool(),
        globalClassic.shuffledClassicPool(),
    ).filter { it.isNotEmpty() }

    if (buckets.isEmpty()) return emptyList()

    val selected = mutableListOf<MetaPreview>()
    val seenKeys = HashSet<String>(limit * 2)
    val indices = IntArray(buckets.size)

    var madeProgress = true
    while (selected.size < limit && madeProgress) {
        madeProgress = false
        for (bIndex in buckets.indices) {
            if (selected.size >= limit) break
            val bucket = buckets[bIndex]
            while (indices[bIndex] < bucket.size) {
                val candidate = bucket[indices[bIndex]++]
                if (seenKeys.add(candidate.stableKey())) {
                    selected += candidate
                    madeProgress = true
                    break
                }
            }
        }
    }

    return selected.shuffled(random)
}
