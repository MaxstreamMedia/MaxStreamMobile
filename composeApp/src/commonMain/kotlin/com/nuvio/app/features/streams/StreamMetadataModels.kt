package com.nuvio.app.features.streams

import kotlinx.serialization.Serializable
import kotlin.math.roundToInt

@Serializable
enum class StreamProbeSource {
    TAG_ONLY,
    HTTP_HEADER,
    HLS_PLAYLIST,
    RANGE_MKV,
}

@Serializable
enum class StreamVideoCodec {
    UNKNOWN,
    H264,
    HEVC,
    VP9,
    AV1,
    MPEG2,
}

@Serializable
enum class StreamHdrFormat {
    SDR,
    HDR10,
    HDR10_PLUS,
    DOLBY_VISION,
    HLG,
}

@Serializable
enum class StreamAudioCodec {
    UNKNOWN,
    AAC,
    MP3,
    OPUS,
    AC3,
    EAC3,
    DTS,
    DTS_HD,
    TRUEHD,
    FLAC,
}

@Serializable
enum class StreamContainer {
    UNKNOWN,
    MKV,
    MP4,
    WEBM,
    HLS,
    DASH,
    AVI,
}

@Serializable
data class StreamTechMetadata(
    val qualityTier: StreamQualityTier = StreamQualityTier.OTHER,
    val width: Int? = null,
    val height: Int? = null,
    val videoCodec: StreamVideoCodec = StreamVideoCodec.UNKNOWN,
    val hdr: StreamHdrFormat = StreamHdrFormat.SDR,
    val audioCodecs: Set<StreamAudioCodec> = emptySet(),
    val audioChannels: Int? = null,
    val hasAtmos: Boolean = false,
    val audioLanguages: List<String> = emptyList(),
    val subtitleLanguages: List<String> = emptyList(),
    val container: StreamContainer = StreamContainer.UNKNOWN,
    val totalBytes: Long? = null,
    val durationMs: Long? = null,
    val estimatedBitrateMbps: Double? = null,
    val supportsRange: Boolean? = null,
    val probeSource: StreamProbeSource = StreamProbeSource.TAG_ONLY,
    val probedAtMs: Long? = null,
) {
    /**
     * Merges a Tier 1 [probed] result onto a Tier 0 tag baseline without losing
     * subtitle tags or size/language hints when the container header omits them.
     */
    fun mergeWith(probed: StreamTechMetadata): StreamTechMetadata {
        val mergedHeight = probed.height ?: height
        val mergedTier = when {
            mergedHeight != null && mergedHeight >= 2000 -> StreamQualityTier.UHD_4K
            mergedHeight != null && mergedHeight >= 1000 -> StreamQualityTier.FHD_1080P
            mergedHeight != null && mergedHeight >= 680 -> StreamQualityTier.HD_720P
            mergedHeight != null && mergedHeight > 0 -> StreamQualityTier.SD
            probed.qualityTier != StreamQualityTier.OTHER -> probed.qualityTier
            else -> qualityTier
        }
        val mergedBytes = probed.totalBytes ?: totalBytes
        val mergedDurationMs = probed.durationMs ?: durationMs
        val computedBitrate = when {
            probed.estimatedBitrateMbps != null && probed.estimatedBitrateMbps > 0.0 -> probed.estimatedBitrateMbps
            mergedBytes != null && mergedBytes > 0L && mergedDurationMs != null && mergedDurationMs > 0L ->
                computeBitrateMbps(mergedBytes, mergedDurationMs / 1000L)
            else -> estimatedBitrateMbps
        }
        return StreamTechMetadata(
            qualityTier = mergedTier,
            width = probed.width ?: width,
            height = mergedHeight,
            videoCodec = if (probed.videoCodec != StreamVideoCodec.UNKNOWN) probed.videoCodec else videoCodec,
            hdr = if (probed.hdr != StreamHdrFormat.SDR) probed.hdr else hdr,
            audioCodecs = probed.audioCodecs.ifEmpty { audioCodecs },
            audioChannels = probed.audioChannels ?: audioChannels,
            hasAtmos = probed.hasAtmos || hasAtmos,
            audioLanguages = (probed.audioLanguages + audioLanguages).distinct(),
            subtitleLanguages = (probed.subtitleLanguages + subtitleLanguages).distinct(),
            container = if (probed.container != StreamContainer.UNKNOWN) probed.container else container,
            totalBytes = mergedBytes,
            durationMs = mergedDurationMs,
            estimatedBitrateMbps = computedBitrate,
            supportsRange = probed.supportsRange ?: supportsRange,
            probeSource = probed.probeSource,
            probedAtMs = probed.probedAtMs ?: probedAtMs,
        )
    }

    fun formatResolutionLabel(): String? = when {
        height != null && height >= 2000 -> "4K"
        height != null && height >= 1000 -> "1080p"
        height != null && height >= 680 -> "720p"
        height != null && height > 0 -> "${height}p"
        qualityTier == StreamQualityTier.UHD_4K -> "4K"
        qualityTier == StreamQualityTier.FHD_1080P -> "1080p"
        qualityTier == StreamQualityTier.HD_720P -> "720p"
        qualityTier == StreamQualityTier.SD -> "SD"
        else -> null
    }

    fun toCardPreviewLine(maxLanguages: Int = 2): String {
        val parts = mutableListOf<String>()
        formatResolutionLabel()?.let(parts::add)
        if (hdr == StreamHdrFormat.DOLBY_VISION) parts += "DV"
        else if (hdr == StreamHdrFormat.HDR10_PLUS) parts += "HDR10+"
        else if (hdr == StreamHdrFormat.HDR10) parts += "HDR"
        if (audioLanguages.isNotEmpty()) {
            parts += audioLanguages
                .take(maxLanguages)
                .joinToString("/") { it.uppercase() }
        }
        estimatedBitrateMbps?.takeIf { it > 0.0 }?.let { mbps ->
            val rounded = (mbps * 10.0).roundToInt() / 10.0
            parts += "~${rounded} Mbps"
        }
        return parts.joinToString(" • ")
    }
}

fun computeBitrateMbps(totalBytes: Long, durationSeconds: Long): Double? {
    if (totalBytes <= 0L || durationSeconds <= 0L) return null
    val mbps = (totalBytes.toDouble() * 8.0) / (durationSeconds.toDouble() * 1_000_000.0)
    return mbps.takeIf { it.isFinite() && it in 0.1..500.0 }
}

enum class PlaybackEngineKind {
    EXOPLAYER,
    LIBMPV,
}

enum class NetworkTransportKind {
    UNKNOWN,
    WIFI,
    ETHERNET,
    CELLULAR,
}

data class NetworkBandwidthSnapshot(
    val transport: NetworkTransportKind = NetworkTransportKind.UNKNOWN,
    val isMetered: Boolean = false,
    val linkDownstreamMbps: Double? = null,
    val measuredEwmaMbps: Double? = null,
    val updatedAtMs: Long = 0L,
) {
    /**
     * Conservative usable bitrate budget in Mbps for ranking & auto-selection.
     * Applies a tighter safety margin on metered/cellular connections.
     */
    val effectiveBandwidthMbps: Double
        get() {
            val base = when {
                measuredEwmaMbps != null && linkDownstreamMbps != null ->
                    minOf(measuredEwmaMbps, linkDownstreamMbps)
                measuredEwmaMbps != null -> measuredEwmaMbps
                linkDownstreamMbps != null -> linkDownstreamMbps
                transport == NetworkTransportKind.ETHERNET -> 50.0
                transport == NetworkTransportKind.WIFI -> 25.0
                transport == NetworkTransportKind.CELLULAR || isMetered -> 8.0
                else -> 15.0
            }.coerceAtLeast(1.0)
            val safetyMargin = if (isMetered || transport == NetworkTransportKind.CELLULAR) 0.55 else 0.70
            return (base * safetyMargin).coerceAtLeast(0.5)
        }

    val shouldAllowTier1ProbeByDefault: Boolean
        get() = !isMetered && transport != NetworkTransportKind.CELLULAR
}

data class DeviceCodecProfile(
    val engine: PlaybackEngineKind = PlaybackEngineKind.EXOPLAYER,
    val hwVideoCodecs: Set<StreamVideoCodec> = setOf(StreamVideoCodec.H264, StreamVideoCodec.HEVC),
    val swVideoCodecs: Set<StreamVideoCodec> = emptySet(),
    val supportsDolbyVision: Boolean = false,
    val supports4kVideo: Boolean = false,
    val hwAudioCodecs: Set<StreamAudioCodec> = setOf(StreamAudioCodec.AAC, StreamAudioCodec.MP3),
    val swAudioCodecs: Set<StreamAudioCodec> = setOf(
        StreamAudioCodec.AC3,
        StreamAudioCodec.EAC3,
        StreamAudioCodec.DTS,
        StreamAudioCodec.DTS_HD,
        StreamAudioCodec.TRUEHD,
        StreamAudioCodec.OPUS,
        StreamAudioCodec.FLAC,
    ),
)

@Serializable
data class StreamHealthRecord(
    val key: String,
    val host: String? = null,
    val successCount: Int = 0,
    val failCount: Int = 0,
    val consecutiveFailures: Int = 0,
    val lastHttpStatus: Int? = null,
    val avgStartupMs: Long? = null,
    val ewmaMbps: Double? = null,
    val quarantineUntilMs: Long = 0L,
    val lastUpdatedMs: Long = 0L,
) {
    fun isQuarantined(nowMs: Long): Boolean = quarantineUntilMs > nowMs
}

data class StreamCompatibilityScore(
    val totalScore: Int,
    val languageScore: Int,
    val codecScore: Int,
    val bandwidthScore: Int,
    val healthScore: Int,
    val qualityScore: Int,
    val isQuarantined: Boolean,
    val bandwidthWarning: String? = null,
    val codecWarning: String? = null,
)

data class CardStreamPreview(
    val contentKey: String,
    val bestStreamUrl: String? = null,
    val metadata: StreamTechMetadata,
    val score: StreamCompatibilityScore? = null,
    val badgeLine: String = metadata.toCardPreviewLine(),
    val subtitleLanguagesLabel: String? = metadata.subtitleLanguages
        .takeIf { it.isNotEmpty() }
        ?.take(3)
        ?.joinToString("/") { it.uppercase() },
    val isProbed: Boolean = metadata.probeSource != StreamProbeSource.TAG_ONLY,
    val updatedAtMs: Long = 0L,
)
