package com.nuvio.app.features.streams

import com.nuvio.app.features.player.MatroskaChapterParser
import kotlin.math.pow

/**
 * Tier 0 (0-I/O) metadata parser + pure-Kotlin Tier 1 parsers for HLS master playlists
 * and Matroska Info/Tracks elements. Safe to run in commonMain and unit-test directly.
 */
object StreamMetadataParser {

    private val HEVC_REGEX = Regex("""(\bhevc\b|\bh\.?265\b|\bx265\b|\bhev1\b|\bhvc1\b)""", RegexOption.IGNORE_CASE)
    private val H264_REGEX = Regex("""(\bavc\b|\bh\.?264\b|\bx264\b|\bavc1\b)""", RegexOption.IGNORE_CASE)
    private val AV1_REGEX = Regex("""(\bav1\b|\bav01\b)""", RegexOption.IGNORE_CASE)
    private val VP9_REGEX = Regex("""(\bvp9\b|\bvp09\b)""", RegexOption.IGNORE_CASE)

    private val DV_REGEX = Regex("""(\bdolby[\s._-]?vision\b|\bdovi\b|\bdv\b|\bdvhe\b|\bdvh1\b)""", RegexOption.IGNORE_CASE)
    private val HDR10_PLUS_REGEX = Regex("""(\bhdr10\+|hdr10plus\b|\bhdr10[\s._-]?plus\b)""", RegexOption.IGNORE_CASE)
    private val HDR10_REGEX = Regex("""(\bhdr10\b|\bhdr\b)""", RegexOption.IGNORE_CASE)
    private val HLG_REGEX = Regex("""\bhlg\b""", RegexOption.IGNORE_CASE)

    private val ATMOS_REGEX = Regex("""\batmos\b""", RegexOption.IGNORE_CASE)
    private val TRUEHD_REGEX = Regex("""(\btrue[\s._-]?hd\b|\bmlp\b)""", RegexOption.IGNORE_CASE)
    private val DTS_HD_REGEX = Regex("""(\bdts[\s._-]?hd\b|\bdts[\s._-]?ma\b|\bdts:x\b|\bdtsx\b)""", RegexOption.IGNORE_CASE)
    private val DTS_REGEX = Regex("""\bdts\b""", RegexOption.IGNORE_CASE)
    private val EAC3_REGEX = Regex("""(\be-?ac-?3(?:\b|(?=\d))|\bdd\+|\bddp(?:\b|(?=\d))|\bddplus(?:\b|(?=\d))|\bec-?3(?:\b|(?=\d)))""", RegexOption.IGNORE_CASE)
    private val AC3_REGEX = Regex("""(\bac-?3(?:\b|(?=\d))|\bdd(?:\b|(?=\d))|\bdolby[\s._-]?digital\b)""", RegexOption.IGNORE_CASE)
    private val AAC_REGEX = Regex("""(\baac(?:\b|(?=\d))|\bmp4a\b)""", RegexOption.IGNORE_CASE)
    private val OPUS_REGEX = Regex("""\bopus\b""", RegexOption.IGNORE_CASE)
    private val FLAC_REGEX = Regex("""\bflac\b""", RegexOption.IGNORE_CASE)
    private val MP3_REGEX = Regex("""\bmp3\b""", RegexOption.IGNORE_CASE)

    private val CHANNELS_71_REGEX = Regex("""(?<!\d)7[\s.]1\b""")
    private val CHANNELS_51_REGEX = Regex("""(?<!\d)5[\s.]1\b""")
    private val CHANNELS_20_REGEX = Regex("""(?<!\d)2[\s.]0\b""")

    private val SUB_ESUB_REGEX = Regex("""(\besubs?\b|\bmsubs?\b|\beng[\s._-]?subs?\b|\bhc[\s._-]?subs?\b|\bmulti[\s._-]?subs?\b|\bsubtitles?\b)""", RegexOption.IGNORE_CASE)
    private val SUB_LANG_TAG_REGEX = Regex("""\b(hi|hin|hindi|en|eng|english|ta|tam|tamil|te|tel|telugu|ml|mal|malayalam|kn|kan|kannada|es|spa|spanish|ja|jpn|ko|kor)\b[\s._-]*subs?\b""", RegexOption.IGNORE_CASE)

    private val SIZE_TEXT_REGEX = Regex("""(\d+(?:\.\d+)?)\s*(GB|GiB|MB|MiB)\b""", RegexOption.IGNORE_CASE)
    private val RUNTIME_HM_REGEX = Regex("""(\d+)\s*h(?:ours?|rs?)?\s*(?:(\d+)\s*m(?:in(?:utes?)?)?)?""", RegexOption.IGNORE_CASE)
    private val RUNTIME_MIN_REGEX = Regex("""(\d+)\s*m(?:in(?:utes?)?)?\b""", RegexOption.IGNORE_CASE)
    private val RUNTIME_CLOCK_REGEX = Regex("""^(\d{1,2}):(\d{2})(?::(\d{2}))?$""")

    fun parseRuntimeSeconds(runtime: String?): Long? {
        val clean = runtime?.trim().orEmpty()
        if (clean.isEmpty()) return null
        RUNTIME_CLOCK_REGEX.matchEntire(clean)?.let { m ->
            val a = m.groupValues[1].toLongOrNull() ?: return null
            val b = m.groupValues[2].toLongOrNull() ?: return null
            val c = m.groupValues[3].toLongOrNull()
            return if (c != null) a * 3600L + b * 60L + c else a * 60L + b
        }
        RUNTIME_HM_REGEX.find(clean)?.let { m ->
            val hours = m.groupValues[1].toLongOrNull() ?: 0L
            val mins = m.groupValues[2].toLongOrNull() ?: 0L
            val total = hours * 3600L + mins * 60L
            if (total > 0L) return total
        }
        RUNTIME_MIN_REGEX.find(clean)?.let { m ->
            val mins = m.groupValues[1].toLongOrNull() ?: return null
            if (mins > 0L) return mins * 60L
        }
        return clean.toLongOrNull()?.takeIf { it > 0L }?.let { it * 60L }
    }

    fun parse(stream: StreamItem, runtimeSeconds: Long? = null): StreamTechMetadata {
        val parsed = stream.clientResolve?.stream?.raw?.parsed
        val text = buildString {
            stream.name?.let { append(it).append(' ') }
            stream.title?.let { append(it).append(' ') }
            stream.description?.let { append(it).append(' ') }
            stream.behaviorHints.filename?.let { append(it).append(' ') }
            parsed?.rawTitle?.let { append(it).append(' ') }
            parsed?.codec?.let { append(it).append(' ') }
            if (parsed != null) {
                parsed.hdr.forEach { append(it).append(' ') }
                parsed.audio.forEach { append(it).append(' ') }
                parsed.channels.forEach { append(it).append(' ') }
                parsed.languages.forEach { append(it).append(' ') }
            }
        }

        val tier = detectStreamQualityTier(stream)
        val videoCodec = detectVideoCodec(text)
        val hdr = detectHdrFormat(text)
        val audioCodecs = detectAudioCodecs(text)
        val hasAtmos = ATMOS_REGEX.containsMatchIn(text)
        val channels = when {
            CHANNELS_71_REGEX.containsMatchIn(text) -> 8
            CHANNELS_51_REGEX.containsMatchIn(text) -> 6
            CHANNELS_20_REGEX.containsMatchIn(text) -> 2
            else -> null
        }

        val audioLangs = LinkedHashSet<String>()
        detectStreamLanguages(stream).forEach { opt ->
            optionToIsoCode(opt)?.let(audioLangs::add)
        }
        parsed?.languages?.forEach { raw ->
            normalizeIsoCode(raw)?.let(audioLangs::add)
        }

        val subtitleLangs = LinkedHashSet<String>()
        stream.externalSubtitles.forEach { sub ->
            normalizeIsoCode(sub.language)?.let(subtitleLangs::add)
        }
        SUB_LANG_TAG_REGEX.findAll(text).forEach { match ->
            normalizeIsoCode(match.groupValues[1])?.let(subtitleLangs::add)
        }
        if (subtitleLangs.isEmpty() && SUB_ESUB_REGEX.containsMatchIn(text)) {
            subtitleLangs += "en"
        }

        val totalBytes = stream.behaviorHints.videoSize?.takeIf { it > 0L }
            ?: stream.clientResolve?.stream?.raw?.size?.takeIf { it > 0L }
            ?: parseSizeBytesFromText(text)
        val parsedDurationSec = parsed?.duration?.takeIf { it > 0L }
        val durationSec = parsedDurationSec ?: runtimeSeconds?.takeIf { it > 0L }
        val bitrate = if (totalBytes != null && durationSec != null) {
            computeBitrateMbps(totalBytes, durationSec)
        } else {
            null
        }

        return StreamTechMetadata(
            qualityTier = tier,
            height = heightHintForTier(tier),
            videoCodec = videoCodec,
            hdr = hdr,
            audioCodecs = audioCodecs,
            audioChannels = channels,
            hasAtmos = hasAtmos,
            audioLanguages = audioLangs.toList(),
            subtitleLanguages = subtitleLangs.toList(),
            container = detectContainer(stream),
            totalBytes = totalBytes,
            durationMs = durationSec?.times(1000L),
            estimatedBitrateMbps = bitrate,
            probeSource = StreamProbeSource.TAG_ONLY,
        )
    }

    fun detectContainer(stream: StreamItem): StreamContainer {
        val hint = listOfNotNull(
            stream.streamType,
            stream.playableDirectUrl?.substringBefore('?'),
            stream.behaviorHints.filename,
        ).joinToString(" ").lowercase()
        return when {
            hint.contains("m3u8") || hint.contains("hls") -> StreamContainer.HLS
            hint.contains(".mpd") || hint.contains("dash") -> StreamContainer.DASH
            hint.contains(".mkv") || hint.contains("matroska") -> StreamContainer.MKV
            hint.contains(".webm") -> StreamContainer.WEBM
            hint.contains(".mp4") || hint.contains(".m4v") -> StreamContainer.MP4
            hint.contains(".avi") -> StreamContainer.AVI
            else -> StreamContainer.UNKNOWN
        }
    }

    private fun detectVideoCodec(text: String): StreamVideoCodec = when {
        AV1_REGEX.containsMatchIn(text) -> StreamVideoCodec.AV1
        HEVC_REGEX.containsMatchIn(text) -> StreamVideoCodec.HEVC
        VP9_REGEX.containsMatchIn(text) -> StreamVideoCodec.VP9
        H264_REGEX.containsMatchIn(text) -> StreamVideoCodec.H264
        else -> StreamVideoCodec.UNKNOWN
    }

    private fun detectHdrFormat(text: String): StreamHdrFormat = when {
        DV_REGEX.containsMatchIn(text) -> StreamHdrFormat.DOLBY_VISION
        HDR10_PLUS_REGEX.containsMatchIn(text) -> StreamHdrFormat.HDR10_PLUS
        HLG_REGEX.containsMatchIn(text) -> StreamHdrFormat.HLG
        HDR10_REGEX.containsMatchIn(text) -> StreamHdrFormat.HDR10
        else -> StreamHdrFormat.SDR
    }

    private fun detectAudioCodecs(text: String): Set<StreamAudioCodec> {
        val out = LinkedHashSet<StreamAudioCodec>()
        if (TRUEHD_REGEX.containsMatchIn(text)) out += StreamAudioCodec.TRUEHD
        if (DTS_HD_REGEX.containsMatchIn(text)) out += StreamAudioCodec.DTS_HD
        else if (DTS_REGEX.containsMatchIn(text)) out += StreamAudioCodec.DTS
        if (EAC3_REGEX.containsMatchIn(text)) out += StreamAudioCodec.EAC3
        else if (AC3_REGEX.containsMatchIn(text)) out += StreamAudioCodec.AC3
        if (OPUS_REGEX.containsMatchIn(text)) out += StreamAudioCodec.OPUS
        if (FLAC_REGEX.containsMatchIn(text)) out += StreamAudioCodec.FLAC
        if (AAC_REGEX.containsMatchIn(text)) out += StreamAudioCodec.AAC
        if (MP3_REGEX.containsMatchIn(text)) out += StreamAudioCodec.MP3
        return out
    }

    private fun parseSizeBytesFromText(text: String): Long? {
        val match = SIZE_TEXT_REGEX.find(text) ?: return null
        val value = match.groupValues[1].toDoubleOrNull() ?: return null
        val unit = match.groupValues[2].uppercase()
        val multiplier = when (unit) {
            "GB" -> 1_000_000_000.0
            "GIB" -> 1024.0.pow(3)
            "MB" -> 1_000_000.0
            "MIB" -> 1024.0.pow(2)
            else -> return null
        }
        return (value * multiplier).toLong().takeIf { it > 0L }
    }

    private fun heightHintForTier(tier: StreamQualityTier): Int? = when (tier) {
        StreamQualityTier.UHD_4K -> 2160
        StreamQualityTier.FHD_1080P -> 1080
        StreamQualityTier.HD_720P -> 720
        StreamQualityTier.SD -> 480
        StreamQualityTier.OTHER -> null
    }

    private fun optionToIsoCode(option: StreamLanguageOption): String? = when (option) {
        StreamLanguageOption.HINDI -> "hi"
        StreamLanguageOption.ENGLISH -> "en"
        StreamLanguageOption.TAMIL -> "ta"
        StreamLanguageOption.TELUGU -> "te"
        StreamLanguageOption.MALAYALAM -> "ml"
        StreamLanguageOption.KANNADA -> "kn"
        StreamLanguageOption.JAPANESE -> "ja"
        StreamLanguageOption.KOREAN -> "ko"
        StreamLanguageOption.SPANISH -> "es"
        StreamLanguageOption.DUAL_AUDIO -> null
    }

    internal fun normalizeIsoCode(raw: String?): String? {
        val clean = raw?.trim()?.lowercase()?.substringBefore('-')?.substringBefore('_').orEmpty()
        if (clean.isEmpty() || clean == "und" || clean == "unknown") return null
        return when (clean) {
            "hi", "hin", "hindi" -> "hi"
            "en", "eng", "english" -> "en"
            "ta", "tam", "tamil" -> "ta"
            "te", "tel", "telugu" -> "te"
            "ml", "mal", "malayalam" -> "ml"
            "kn", "kan", "kannada" -> "kn"
            "ja", "jpn", "japanese" -> "ja"
            "ko", "kor", "korean" -> "ko"
            "es", "spa", "spanish", "latino", "castellano" -> "es"
            "fr", "fre", "fra", "french" -> "fr"
            "de", "ger", "deu", "german" -> "de"
            else -> clean.takeIf { it.length in 2..3 && it.all(Char::isLetter) }
        }
    }
}

/**
 * Pure-Kotlin HLS master playlist parser for Tier 1 lightweight probing.
 */
object HlsManifestProbeParser {
    private val ATTR_REGEX = Regex("""([A-Z0-9-]+)=("([^"]*)"|[^,]*)""")

    fun parseMasterPlaylist(body: String, probedAtMs: Long? = null): StreamTechMetadata? {
        if (!body.contains("#EXTM3U", ignoreCase = true)) return null
        var maxBandwidthBps = 0L
        var bestWidth: Int? = null
        var bestHeight: Int? = null
        var bestVideoCodec = StreamVideoCodec.UNKNOWN
        var hdr = StreamHdrFormat.SDR
        val audioCodecs = LinkedHashSet<StreamAudioCodec>()
        val audioLanguages = LinkedHashSet<String>()
        val subtitleLanguages = LinkedHashSet<String>()

        body.lineSequence().forEach { rawLine ->
            val line = rawLine.trim()
            when {
                line.startsWith("#EXT-X-STREAM-INF:") -> {
                    val attrs = parseAttributes(line.removePrefix("#EXT-X-STREAM-INF:"))
                    val bw = attrs["AVERAGE-BANDWIDTH"]?.toLongOrNull()
                        ?: attrs["BANDWIDTH"]?.toLongOrNull()
                        ?: 0L
                    if (bw >= maxBandwidthBps) {
                        maxBandwidthBps = bw
                        attrs["RESOLUTION"]?.split('x', 'X')?.let { dims ->
                            if (dims.size == 2) {
                                bestWidth = dims[0].toIntOrNull()
                                bestHeight = dims[1].toIntOrNull()
                            }
                        }
                    }
                    attrs["VIDEO-RANGE"]?.uppercase()?.let { range ->
                        if (range == "PQ" && hdr == StreamHdrFormat.SDR) hdr = StreamHdrFormat.HDR10
                        if (range == "HLG" && hdr == StreamHdrFormat.SDR) hdr = StreamHdrFormat.HLG
                    }
                    attrs["CODECS"]?.split(',')?.forEach { token ->
                        val c = token.trim().lowercase()
                        when {
                            c.startsWith("dvh1") || c.startsWith("dvhe") -> {
                                hdr = StreamHdrFormat.DOLBY_VISION
                                bestVideoCodec = StreamVideoCodec.HEVC
                            }
                            c.startsWith("av01") -> bestVideoCodec = StreamVideoCodec.AV1
                            c.startsWith("hvc1") || c.startsWith("hev1") ->
                                if (bestVideoCodec == StreamVideoCodec.UNKNOWN) bestVideoCodec = StreamVideoCodec.HEVC
                            c.startsWith("vp09") || c.startsWith("vp9") ->
                                if (bestVideoCodec == StreamVideoCodec.UNKNOWN) bestVideoCodec = StreamVideoCodec.VP9
                            c.startsWith("avc1") ->
                                if (bestVideoCodec == StreamVideoCodec.UNKNOWN) bestVideoCodec = StreamVideoCodec.H264
                            c.startsWith("ec-3") -> audioCodecs += StreamAudioCodec.EAC3
                            c.startsWith("ac-3") -> audioCodecs += StreamAudioCodec.AC3
                            c.startsWith("mp4a") -> audioCodecs += StreamAudioCodec.AAC
                            c.startsWith("opus") -> audioCodecs += StreamAudioCodec.OPUS
                            c.startsWith("flac") -> audioCodecs += StreamAudioCodec.FLAC
                        }
                    }
                }
                line.startsWith("#EXT-X-MEDIA:") -> {
                    val attrs = parseAttributes(line.removePrefix("#EXT-X-MEDIA:"))
                    val type = attrs["TYPE"]?.uppercase()
                    val lang = StreamMetadataParser.normalizeIsoCode(attrs["LANGUAGE"])
                    if (type == "AUDIO" && lang != null) audioLanguages += lang
                    if (type == "SUBTITLES" && lang != null) subtitleLanguages += lang
                }
            }
        }

        if (maxBandwidthBps == 0L && bestHeight == null && audioLanguages.isEmpty() && subtitleLanguages.isEmpty()) {
            return null
        }

        val tier = when {
            bestHeight != null && bestHeight!! >= 2000 -> StreamQualityTier.UHD_4K
            bestHeight != null && bestHeight!! >= 1000 -> StreamQualityTier.FHD_1080P
            bestHeight != null && bestHeight!! >= 680 -> StreamQualityTier.HD_720P
            bestHeight != null && bestHeight!! > 0 -> StreamQualityTier.SD
            else -> StreamQualityTier.OTHER
        }
        return StreamTechMetadata(
            qualityTier = tier,
            width = bestWidth,
            height = bestHeight,
            videoCodec = bestVideoCodec,
            hdr = hdr,
            audioCodecs = audioCodecs,
            audioLanguages = audioLanguages.toList(),
            subtitleLanguages = subtitleLanguages.toList(),
            container = StreamContainer.HLS,
            estimatedBitrateMbps = if (maxBandwidthBps > 0L) maxBandwidthBps / 1_000_000.0 else null,
            probeSource = StreamProbeSource.HLS_PLAYLIST,
            probedAtMs = probedAtMs,
        )
    }

    private fun parseAttributes(input: String): Map<String, String> =
        buildMap {
            ATTR_REGEX.findAll(input).forEach { match ->
                val key = match.groupValues[1].uppercase()
                val rawVal = match.groupValues[2]
                val value = if (match.groupValues[3].isNotEmpty() || (rawVal.startsWith('"') && rawVal.endsWith('"'))) {
                    match.groupValues[3]
                } else {
                    rawVal
                }
                put(key, value)
            }
        }
}

/**
 * Pure-Kotlin Matroska Info + Tracks EBML parser reusing [MatroskaChapterParser]'s VINT reader.
 * Zero I/O — works on byte slices already fetched over HTTP Range requests.
 */
object MatroskaTracksParser {
    const val ID_INFO = 0x1549A966L
    const val ID_TRACKS = 0x1654AE6BL
    private const val ID_TIMECODE_SCALE = 0x2AD7B1L
    private const val ID_DURATION = 0x4489L
    private const val ID_TRACK_ENTRY = 0xAEL
    private const val ID_TRACK_TYPE = 0x83L
    private const val ID_CODEC_ID = 0x86L
    private const val ID_LANGUAGE = 0x22B59CL
    private const val ID_LANGUAGE_IETF = 0x22B59DL
    private const val ID_VIDEO = 0xE0L
    private const val ID_PIXEL_WIDTH = 0xB0L
    private const val ID_PIXEL_HEIGHT = 0xBAL
    private const val ID_AUDIO = 0xE1L
    private const val ID_CHANNELS = 0x9FL

    data class SectionPositions(
        val segmentDataStart: Long,
        val seekHeadPosition: Long?,
        val infoPosition: Long?,
        val tracksPosition: Long?,
    )

    fun findSections(head: ByteArray): SectionPositions? {
        var position = 0L
        var segment: MatroskaChapterParser.Element? = null
        for (attempt in 0 until 8) {
            val element = MatroskaChapterParser.readElement(head, position) ?: return null
            if (element.id == MatroskaChapterParser.ID_SEGMENT) {
                segment = element
                break
            }
            position = element.end ?: return null
        }
        val segmentStart = segment?.dataOffset ?: return null
        var seekHead: Long? = null
        var info: Long? = null
        var tracks: Long? = null
        position = segmentStart
        while (position < head.size) {
            val element = MatroskaChapterParser.readElement(head, position) ?: break
            when (element.id) {
                MatroskaChapterParser.ID_SEEK_HEAD -> if (seekHead == null) seekHead = position
                ID_INFO -> if (info == null) info = position
                ID_TRACKS -> if (tracks == null) tracks = position
                MatroskaChapterParser.ID_CLUSTER -> break
            }
            if (info != null && tracks != null) break
            position = element.end ?: break
        }
        return SectionPositions(segmentStart, seekHead, info, tracks)
    }

    fun parse(
        infoElementBytes: ByteArray?,
        tracksElementBytes: ByteArray?,
        totalBytes: Long? = null,
        probedAtMs: Long? = null,
    ): StreamTechMetadata? {
        val durationMs = infoElementBytes?.let(::parseDurationMs)
        var width: Int? = null
        var height: Int? = null
        var videoCodec = StreamVideoCodec.UNKNOWN
        val audioCodecs = LinkedHashSet<StreamAudioCodec>()
        var maxChannels: Int? = null
        val audioLangs = LinkedHashSet<String>()
        val subLangs = LinkedHashSet<String>()

        if (tracksElementBytes != null) {
            val root = MatroskaChapterParser.readElement(tracksElementBytes, 0L)
            if (root != null && root.id == ID_TRACKS) {
                MatroskaChapterParser.children(tracksElementBytes, root)
                    .filter { it.id == ID_TRACK_ENTRY }
                    .forEach { entry ->
                        val fields = MatroskaChapterParser.children(tracksElementBytes, entry)
                        val trackType = fields.firstOrNull { it.id == ID_TRACK_TYPE }
                            ?.let { MatroskaChapterParser.readUnsigned(tracksElementBytes, it) }
                        val codecId = fields.firstOrNull { it.id == ID_CODEC_ID }
                            ?.let { MatroskaChapterParser.readUtf8(tracksElementBytes, it) }
                            ?.uppercase()
                        val rawLang = fields.firstOrNull { it.id == ID_LANGUAGE_IETF }
                            ?.let { MatroskaChapterParser.readUtf8(tracksElementBytes, it) }
                            ?: fields.firstOrNull { it.id == ID_LANGUAGE }
                                ?.let { MatroskaChapterParser.readUtf8(tracksElementBytes, it) }
                        val lang = StreamMetadataParser.normalizeIsoCode(rawLang)
                        when (trackType) {
                            1L -> {
                                // Video track
                                if (videoCodec == StreamVideoCodec.UNKNOWN && codecId != null) {
                                    videoCodec = mapMkvVideoCodec(codecId)
                                }
                                fields.firstOrNull { it.id == ID_VIDEO }?.let { video ->
                                    val vf = MatroskaChapterParser.children(tracksElementBytes, video)
                                    width = vf.firstOrNull { it.id == ID_PIXEL_WIDTH }
                                        ?.let { MatroskaChapterParser.readUnsigned(tracksElementBytes, it)?.toInt() }
                                        ?: width
                                    height = vf.firstOrNull { it.id == ID_PIXEL_HEIGHT }
                                        ?.let { MatroskaChapterParser.readUnsigned(tracksElementBytes, it)?.toInt() }
                                        ?: height
                                }
                            }
                            2L -> {
                                // Audio track
                                if (codecId != null) {
                                    mapMkvAudioCodec(codecId).takeIf { it != StreamAudioCodec.UNKNOWN }?.let(audioCodecs::add)
                                }
                                if (lang != null) audioLangs += lang
                                fields.firstOrNull { it.id == ID_AUDIO }?.let { audio ->
                                    val ch = MatroskaChapterParser.children(tracksElementBytes, audio)
                                        .firstOrNull { it.id == ID_CHANNELS }
                                        ?.let { MatroskaChapterParser.readUnsigned(tracksElementBytes, it)?.toInt() }
                                    if (ch != null && (maxChannels == null || ch > maxChannels!!)) {
                                        maxChannels = ch
                                    }
                                }
                            }
                            17L -> {
                                // Subtitle track
                                if (lang != null) subLangs += lang
                            }
                        }
                    }
            }
        }

        if (durationMs == null && height == null && videoCodec == StreamVideoCodec.UNKNOWN &&
            audioCodecs.isEmpty() && audioLangs.isEmpty() && subLangs.isEmpty()
        ) {
            return null
        }

        val tier = when {
            height != null && height!! >= 2000 -> StreamQualityTier.UHD_4K
            height != null && height!! >= 1000 -> StreamQualityTier.FHD_1080P
            height != null && height!! >= 680 -> StreamQualityTier.HD_720P
            height != null && height!! > 0 -> StreamQualityTier.SD
            else -> StreamQualityTier.OTHER
        }
        val bitrate = if (totalBytes != null && durationMs != null && durationMs > 0L) {
            computeBitrateMbps(totalBytes, durationMs / 1000L)
        } else {
            null
        }
        return StreamTechMetadata(
            qualityTier = tier,
            width = width,
            height = height,
            videoCodec = videoCodec,
            audioCodecs = audioCodecs,
            audioChannels = maxChannels,
            audioLanguages = audioLangs.toList(),
            subtitleLanguages = subLangs.toList(),
            container = StreamContainer.MKV,
            totalBytes = totalBytes,
            durationMs = durationMs,
            estimatedBitrateMbps = bitrate,
            supportsRange = true,
            probeSource = StreamProbeSource.RANGE_MKV,
            probedAtMs = probedAtMs,
        )
    }

    private fun parseDurationMs(infoBytes: ByteArray): Long? {
        val root = MatroskaChapterParser.readElement(infoBytes, 0L) ?: return null
        if (root.id != ID_INFO) return null
        val fields = MatroskaChapterParser.children(infoBytes, root)
        val scaleNs = fields.firstOrNull { it.id == ID_TIMECODE_SCALE }
            ?.let { MatroskaChapterParser.readUnsigned(infoBytes, it) }
            ?: 1_000_000L
        val durationElem = fields.firstOrNull { it.id == ID_DURATION } ?: return null
        val rawFloat = readFloat(infoBytes, durationElem) ?: return null
        if (!rawFloat.isFinite() || rawFloat <= 0.0) return null
        return ((rawFloat * scaleNs.toDouble()) / 1_000_000.0).toLong().takeIf { it > 0L }
    }

    private fun readFloat(bytes: ByteArray, element: MatroskaChapterParser.Element): Double? {
        val offset = element.dataOffset.toInt()
        return when (element.dataSize) {
            4L -> {
                val bits = ((bytes[offset].toInt() and 0xFF) shl 24) or
                    ((bytes[offset + 1].toInt() and 0xFF) shl 16) or
                    ((bytes[offset + 2].toInt() and 0xFF) shl 8) or
                    (bytes[offset + 3].toInt() and 0xFF)
                Float.fromBits(bits).toDouble()
            }
            8L -> {
                var bits = 0L
                for (i in 0 until 8) {
                    bits = (bits shl 8) or (bytes[offset + i].toLong() and 0xFFL)
                }
                Double.fromBits(bits)
            }
            else -> null
        }
    }

    private fun mapMkvVideoCodec(codecId: String): StreamVideoCodec = when {
        codecId.contains("HEVC") || codecId.contains("H265") -> StreamVideoCodec.HEVC
        codecId.contains("AVC") || codecId.contains("H264") -> StreamVideoCodec.H264
        codecId.contains("AV1") -> StreamVideoCodec.AV1
        codecId.contains("VP9") -> StreamVideoCodec.VP9
        codecId.contains("MPEG2") -> StreamVideoCodec.MPEG2
        else -> StreamVideoCodec.UNKNOWN
    }

    private fun mapMkvAudioCodec(codecId: String): StreamAudioCodec = when {
        codecId.contains("TRUEHD") -> StreamAudioCodec.TRUEHD
        codecId.contains("EAC3") -> StreamAudioCodec.EAC3
        codecId.contains("AC3") -> StreamAudioCodec.AC3
        codecId.contains("DTS") -> StreamAudioCodec.DTS
        codecId.contains("OPUS") -> StreamAudioCodec.OPUS
        codecId.contains("FLAC") -> StreamAudioCodec.FLAC
        codecId.contains("AAC") -> StreamAudioCodec.AAC
        codecId.contains("MPEG/L3") -> StreamAudioCodec.MP3
        else -> StreamAudioCodec.UNKNOWN
    }
}
