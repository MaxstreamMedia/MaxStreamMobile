package com.nuvio.app.features.streams

internal val DEFAULT_PREFERRED_AUDIO_LANGUAGES: List<String> = listOf("hi", "en")
internal const val DEFAULT_MAX_LINKS_PER_PROVIDER = 2
internal const val DEFAULT_MAX_TOTAL_CURATED_LINKS = 6

internal const val FOUR_K_DISCLAIMER_MESSAGE =
    "4K may take longer to load and can buffer depending on your network."

internal const val ONLY_FOUR_K_MOBILE_MESSAGE =
    "Only 4K source available — may buffer on mobile."

enum class StreamQualityTier(val sortOrder: Int) {
    UHD_4K(0),
    FHD_1080P(1),
    HD_720P(2),
    SD(3),
    OTHER(4),
}

private val FOUR_K_REGEX = Regex("""(\b4k\b|\b2160p\b|\buhd\b)""", RegexOption.IGNORE_CASE)
private val FHD_1080P_REGEX = Regex("""(\b1080p\b|\bfhd\b|\bfull[\s._-]?hd\b)""", RegexOption.IGNORE_CASE)
private val HD_720P_REGEX = Regex("""(\b720p\b|\bhd\b)""", RegexOption.IGNORE_CASE)
private val SD_REGEX = Regex("""(\b480p\b|\b360p\b|\bsd\b)""", RegexOption.IGNORE_CASE)

private fun StreamItem.qualitySearchText(): String = listOfNotNull(
    name,
    title,
    description,
    behaviorHints.filename,
).joinToString(" ")

internal fun isFourKStream(stream: StreamItem): Boolean =
    FOUR_K_REGEX.containsMatchIn(stream.qualitySearchText())

internal fun detectStreamQualityTier(stream: StreamItem): StreamQualityTier {
    val text = stream.qualitySearchText()
    return when {
        FOUR_K_REGEX.containsMatchIn(text) -> StreamQualityTier.UHD_4K
        FHD_1080P_REGEX.containsMatchIn(text) -> StreamQualityTier.FHD_1080P
        HD_720P_REGEX.containsMatchIn(text) -> StreamQualityTier.HD_720P
        SD_REGEX.containsMatchIn(text) -> StreamQualityTier.SD
        else -> StreamQualityTier.OTHER
    }
}

internal fun resolvePreferredAudioCodes(
    preferredAudioCode: String?,
    secondaryAudioCode: String?,
): List<String> {
    val saved = listOfNotNull(
        preferredAudioCode?.trim()?.lowercase()?.takeIf { it.isNotEmpty() },
        secondaryAudioCode?.trim()?.lowercase()?.takeIf { it.isNotEmpty() },
    ).distinct()
    return saved.ifEmpty { DEFAULT_PREFERRED_AUDIO_LANGUAGES }
}

internal fun filterStreamsByDeviceQuality(
    streams: List<StreamItem>,
    allowFourK: Boolean,
): Pair<List<StreamItem>, Boolean> {
    if (allowFourK || streams.isEmpty()) return streams to false
    val capped = streams.filterNot(::isFourKStream)
    return if (capped.isNotEmpty()) {
        capped to false
    } else {
        // Edge-case fallback: never show a blank screen if only 4K sources exist.
        streams to true
    }
}

internal fun streamDedupKey(stream: StreamItem): String {
    val url = stream.playableDirectUrl?.lowercase()?.trim()
    val hash = stream.infoHash?.lowercase()?.trim()
    val quality = detectStreamQualityTier(stream).name
    val langs = detectStreamLanguages(stream).map { it.name }.sorted().joinToString(",")
    return when {
        !url.isNullOrEmpty() -> "u|$url"
        !hash.isNullOrEmpty() -> "h|$hash|${stream.fileIdx ?: -1}"
        else -> "t|${stream.title?.trim()?.lowercase().orEmpty()}|${stream.name?.trim()?.lowercase().orEmpty()}|$quality|$langs"
    }
}

internal data class CuratedStreamGroupsResult(
    val groups: List<AddonStreamGroup>,
    val totalAvailableCount: Int,
    val visibleCount: Int,
    val hiddenCount: Int,
    val hasFourKVisible: Boolean,
    val onlyFourKFallback: Boolean,
)

internal fun curateStreamGroups(
    groups: List<AddonStreamGroup>,
    selectedLanguage: StreamLanguageOption?,
    preferredAudioCode: String?,
    secondaryAudioCode: String?,
    allowFourK: Boolean,
    expanded: Boolean,
    maxPerProvider: Int = DEFAULT_MAX_LINKS_PER_PROVIDER,
    maxTotal: Int = DEFAULT_MAX_TOTAL_CURATED_LINKS,
    rankingContext: StreamRankingContext? = null,
): CuratedStreamGroupsResult {
    val allInputStreams = groups.flatMap { it.streams }
    val nonFourKExistsAcrossGroups = allowFourK || allInputStreams.any { !isFourKStream(it) }
    val onlyFourKFallback = !allowFourK && allInputStreams.isNotEmpty() && !nonFourKExistsAcrossGroups

    val qualityScopedGroups = groups.map { group ->
        val filtered = if (allowFourK || onlyFourKFallback) {
            group.streams
        } else {
            group.streams.filterNot(::isFourKStream)
        }
        group.copy(streams = filtered)
    }

    val preferredCodes = resolvePreferredAudioCodes(preferredAudioCode, secondaryAudioCode)
    val preferredOptions = preferredCodes.mapNotNull(::mapPlaybackLanguageCode).distinct()
    val preferredSet = preferredOptions.toSet()

    // Fast-link-aware fallback: only strictly hide non-preferred languages when at least
    // one playable fast/HTTP link actually matches the preferred language(s).
    val hasFastPreferredMatch = selectedLanguage == null &&
        preferredSet.isNotEmpty() &&
        qualityScopedGroups.any { group ->
            group.streams.any { stream ->
                isFastLink(stream) && detectStreamLanguages(stream).any { it in preferredSet }
            }
        }

    val seenDedupKeys = LinkedHashSet<String>()
    val rankedGroups = qualityScopedGroups.mapNotNull { group ->
        val filtered = when {
            selectedLanguage != null ->
                group.streams.filter { selectedLanguage in detectStreamLanguages(it) }
            hasFastPreferredMatch ->
                group.streams.filter { stream ->
                    detectStreamLanguages(stream).any { it in preferredSet }
                }
            else -> group.streams
        }
        if ((selectedLanguage != null || hasFastPreferredMatch) && filtered.isEmpty() && !group.isLoading) {
            return@mapNotNull null
        }
        val ranked = if (rankingContext != null) {
            val effectiveContext = rankingContext.copy(
                preferredAudioCode = rankingContext.preferredAudioCode ?: preferredAudioCode,
                secondaryAudioCode = rankingContext.secondaryAudioCode ?: secondaryAudioCode,
                allowFourK = rankingContext.allowFourK && allowFourK,
            )
            StreamCompatibilityRanker.rank(filtered, effectiveContext)
        } else {
            filtered.sortedBy { stream ->
                val langs = detectStreamLanguages(stream)
                val prefIdx = preferredOptions.indexOfFirst { it in langs }
                val langRank = when {
                    prefIdx >= 0 -> prefIdx
                    StreamLanguageOption.DUAL_AUDIO in langs -> preferredOptions.size
                    else -> preferredOptions.size + 1
                }
                val speedRank = when {
                    isFastLink(stream) -> 0
                    isVerifiedLink(stream) -> 1
                    else -> 2
                }
                val tierRank = detectStreamQualityTier(stream).sortOrder
                speedRank * 1000 + langRank * 100 + tierRank
            }
        }
        val deduped = ranked.filter { seenDedupKeys.add(streamDedupKey(it)) }
        if (deduped.isEmpty() && !group.isLoading) return@mapNotNull null
        group.copy(streams = deduped)
    }

    val totalAvailable = rankedGroups.sumOf { it.streams.size }
    if (expanded) {
        val visibleAll = rankedGroups.flatMap { it.streams }
        return CuratedStreamGroupsResult(
            groups = rankedGroups,
            totalAvailableCount = totalAvailable,
            visibleCount = visibleAll.size,
            hiddenCount = 0,
            hasFourKVisible = visibleAll.any(::isFourKStream),
            onlyFourKFallback = onlyFourKFallback,
        )
    }

    var remaining = maxTotal.coerceAtLeast(1)
    val cappedGroups = rankedGroups.mapNotNull { group ->
        if (group.streams.isEmpty()) {
            return@mapNotNull if (group.isLoading) group else null
        }
        if (remaining <= 0) return@mapNotNull null
        // Pick best distinct quality tiers first within each provider up to maxPerProvider.
        val picked = ArrayList<StreamItem>(minOf(maxPerProvider, remaining))
        val seenTiers = HashSet<StreamQualityTier>()
        for (stream in group.streams) {
            if (picked.size >= maxPerProvider || picked.size >= remaining) break
            val tier = detectStreamQualityTier(stream)
            if (seenTiers.add(tier)) picked += stream
        }
        if (picked.size < maxPerProvider && picked.size < remaining) {
            for (stream in group.streams) {
                if (picked.size >= maxPerProvider || picked.size >= remaining) break
                if (stream !in picked) picked += stream
            }
        }
        remaining -= picked.size
        group.copy(streams = picked)
    }

    val visibleItems = cappedGroups.flatMap { it.streams }
    return CuratedStreamGroupsResult(
        groups = cappedGroups,
        totalAvailableCount = totalAvailable,
        visibleCount = visibleItems.size,
        hiddenCount = (totalAvailable - visibleItems.size).coerceAtLeast(0),
        hasFourKVisible = visibleItems.any(::isFourKStream),
        onlyFourKFallback = onlyFourKFallback,
    )
}
