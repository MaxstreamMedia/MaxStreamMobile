package com.nuvio.app.features.streams

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

enum class StreamLanguageOption(val label: String) {
    HINDI("Hindi"),
    ENGLISH("English"),
    DUAL_AUDIO("Dual Audio"),
    TAMIL("Tamil"),
    TELUGU("Telugu"),
    MALAYALAM("Malayalam"),
    KANNADA("Kannada"),
    JAPANESE("Japanese"),
    KOREAN("Korean"),
    SPANISH("Spanish"),
}

private val HINDI_REGEX = Regex("""(\bhindi\b|\bhin\b|\bहिन्दी\b|\bहिंदी\b|🇮🇳)""", RegexOption.IGNORE_CASE)
private val ENGLISH_REGEX = Regex("""(\benglish\b|\beng\b|🇺🇸|🇬🇧)""", RegexOption.IGNORE_CASE)
private val DUAL_AUDIO_REGEX = Regex("""(\bdual[\s._-]?audio\b|\bmulti[\s._-]?audio\b|\bdual\b)""", RegexOption.IGNORE_CASE)
private val TAMIL_REGEX = Regex("""(\btamil\b|\btam\b)""", RegexOption.IGNORE_CASE)
private val TELUGU_REGEX = Regex("""(\btelugu\b|\btel\b)""", RegexOption.IGNORE_CASE)
private val MALAYALAM_REGEX = Regex("""(\bmalayalam\b|\bmal\b)""", RegexOption.IGNORE_CASE)
private val KANNADA_REGEX = Regex("""(\bkannada\b|\bkan\b)""", RegexOption.IGNORE_CASE)
private val JAPANESE_REGEX = Regex("""(\bjapanese\b|\bjpn\b|\bjap\b|🇯🇵)""", RegexOption.IGNORE_CASE)
private val KOREAN_REGEX = Regex("""(\bkorean\b|\bkor\b|🇰🇷)""", RegexOption.IGNORE_CASE)
private val SPANISH_REGEX = Regex("""(\bspanish\b|\bespañol\b|\bspa\b|\blatino\b|\bcastellano\b|🇪🇸|🇲🇽)""", RegexOption.IGNORE_CASE)

internal fun detectStreamLanguages(stream: StreamItem): Set<StreamLanguageOption> {
    val haystack = buildString {
        stream.name?.let { append(it).append(' ') }
        stream.title?.let { append(it).append(' ') }
        stream.description?.let { append(it).append(' ') }
        stream.sourceName?.let { append(it).append(' ') }
        stream.behaviorHints.filename?.let { append(it).append(' ') }
    }
    if (haystack.isBlank()) return emptySet()

    val found = LinkedHashSet<StreamLanguageOption>()
    if (HINDI_REGEX.containsMatchIn(haystack)) found += StreamLanguageOption.HINDI
    if (ENGLISH_REGEX.containsMatchIn(haystack)) found += StreamLanguageOption.ENGLISH
    if (DUAL_AUDIO_REGEX.containsMatchIn(haystack)) found += StreamLanguageOption.DUAL_AUDIO
    if (TAMIL_REGEX.containsMatchIn(haystack)) found += StreamLanguageOption.TAMIL
    if (TELUGU_REGEX.containsMatchIn(haystack)) found += StreamLanguageOption.TELUGU
    if (MALAYALAM_REGEX.containsMatchIn(haystack)) found += StreamLanguageOption.MALAYALAM
    if (KANNADA_REGEX.containsMatchIn(haystack)) found += StreamLanguageOption.KANNADA
    if (JAPANESE_REGEX.containsMatchIn(haystack)) found += StreamLanguageOption.JAPANESE
    if (KOREAN_REGEX.containsMatchIn(haystack)) found += StreamLanguageOption.KOREAN
    if (SPANISH_REGEX.containsMatchIn(haystack)) found += StreamLanguageOption.SPANISH
    return found
}

internal fun mapPlaybackLanguageCode(code: String?): StreamLanguageOption? {
    return when (code?.trim()?.lowercase()) {
        "hi", "hin", "hindi" -> StreamLanguageOption.HINDI
        "en", "eng", "english" -> StreamLanguageOption.ENGLISH
        "ta", "tam", "tamil" -> StreamLanguageOption.TAMIL
        "te", "tel", "telugu" -> StreamLanguageOption.TELUGU
        "ml", "mal", "malayalam" -> StreamLanguageOption.MALAYALAM
        "kn", "kan", "kannada" -> StreamLanguageOption.KANNADA
        "ja", "jpn", "japanese" -> StreamLanguageOption.JAPANESE
        "ko", "kor", "korean" -> StreamLanguageOption.KOREAN
        "es", "spa", "spanish" -> StreamLanguageOption.SPANISH
        else -> null
    }
}

internal fun collectAvailableLanguageCounts(groups: List<AddonStreamGroup>): Map<StreamLanguageOption, Int> {
    val counts = LinkedHashMap<StreamLanguageOption, Int>()
    groups.forEach { group ->
        group.streams.forEach { stream ->
            detectStreamLanguages(stream).forEach { lang ->
                counts[lang] = (counts[lang] ?: 0) + 1
            }
        }
    }
    return counts
}

private val FAST_CACHED_REGEX = Regex("""(\[RD\+\]|\[AD\+\]|\[PM\+\]|\[TB\+\]|\[DL\+\]|⚡|\bcached\b|\binstant\b)""", RegexOption.IGNORE_CASE)
private val SEEDER_COUNT_REGEX = Regex("""(?:👤|👥|seeders?:?)\s*(\d+)""", RegexOption.IGNORE_CASE)

internal fun isFastLink(stream: StreamItem): Boolean {
    val url = stream.url.orEmpty()
    if (url.startsWith("http", ignoreCase = true) && !stream.needsLocalDebridResolve) {
        return true
    }
    val text = listOfNotNull(stream.name, stream.title, stream.description).joinToString(" ")
    if (FAST_CACHED_REGEX.containsMatchIn(text)) return true
    val seeders = SEEDER_COUNT_REGEX.find(text)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
    return seeders >= 15
}

internal fun isVerifiedLink(stream: StreamItem): Boolean {
    if (isFastLink(stream)) return true
    val source = listOfNotNull(stream.addonName, stream.sourceName).joinToString(" ").lowercase()
    return source.contains("torrentio") ||
        source.contains("mediafusion") ||
        source.contains("comet") ||
        source.contains("knightcrawler") ||
        source.contains("nuvio") ||
        source.contains("maxstream")
}

internal fun applyLanguageSortAndFilter(
    groups: List<AddonStreamGroup>,
    selectedLanguage: StreamLanguageOption?,
    preferredAudioCode: String?,
    secondaryAudioCode: String?,
): List<AddonStreamGroup> {
    val primary = mapPlaybackLanguageCode(preferredAudioCode)
    val secondary = mapPlaybackLanguageCode(secondaryAudioCode)

    return groups.mapNotNull { group ->
        val filteredStreams = if (selectedLanguage == null) {
            group.streams
        } else {
            group.streams.filter { selectedLanguage in detectStreamLanguages(it) }
        }
        if (selectedLanguage != null && filteredStreams.isEmpty() && !group.isLoading) {
            return@mapNotNull null
        }
        val sortedStreams = filteredStreams.sortedBy { stream ->
            val langs = detectStreamLanguages(stream)
            val langRank = when {
                primary != null && primary in langs -> 0
                secondary != null && secondary in langs -> 1
                StreamLanguageOption.DUAL_AUDIO in langs -> 2
                else -> 3
            }
            val speedRank = when {
                isFastLink(stream) -> 0
                isVerifiedLink(stream) -> 1
                else -> 2
            }
            langRank * 10 + speedRank
        }
        group.copy(streams = sortedStreams)
    }
}

@Composable
internal fun LanguageFilterRow(
    languageCounts: Map<StreamLanguageOption, Int>,
    selectedLanguage: StreamLanguageOption?,
    onLanguageSelected: (StreamLanguageOption?) -> Unit,
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
    spacing: Dp = 8.dp,
) {
    val options = StreamLanguageOption.entries.filter { (languageCounts[it] ?: 0) > 0 }
    if (options.isEmpty()) return

    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(contentPadding),
        horizontalArrangement = Arrangement.spacedBy(spacing),
    ) {
        FilterChip(
            label = "All Languages",
            isSelected = selectedLanguage == null,
            onClick = { onLanguageSelected(null) },
        )
        options.forEach { option ->
            val count = languageCounts[option] ?: 0
            FilterChip(
                label = "${option.label} ($count)",
                isSelected = selectedLanguage == option,
                onClick = {
                    onLanguageSelected(if (selectedLanguage == option) null else option)
                },
            )
        }
    }
}
