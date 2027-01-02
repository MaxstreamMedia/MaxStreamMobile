package com.nuvio.app.features.streams

data class StreamRankingContext(
    val preferredAudioCode: String? = null,
    val secondaryAudioCode: String? = null,
    val allowFourK: Boolean = true,
    val network: NetworkBandwidthSnapshot = NetworkBandwidthMonitor.current(),
    val codecProfile: DeviceCodecProfile = DeviceCodecCapabilityProvider.profileFor(PlaybackEngineKind.EXOPLAYER),
    val nowMs: Long = epochMs(),
    val healthLookup: (url: String) -> StreamHealthRecord? = StreamHealthStore::urlRecord,
    val hostHealthLookup: (url: String) -> StreamHealthRecord? = StreamHealthStore::hostRecord,
    val isQuarantinedLookup: (url: String, nowMs: Long) -> Boolean = StreamHealthStore::isQuarantined,
)

/**
 * Tier 2 network-aware compatibility ranker.
 * Transparently scores streams by:
 * 1. Preferred language match (defaulting to Indian defaults: ["hi", "en"])
 * 2. Device + player codec/HDR compatibility
 * 3. Estimated bitrate fit against effectiveBandwidthMbps (with metered safety margin)
 * 4. Provider/URL health & failure quarantine history
 * 5. Resolution tier (respecting allowFourK device policy)
 */
object StreamCompatibilityRanker {

    fun score(
        stream: StreamItem,
        context: StreamRankingContext,
        runtimeSeconds: Long? = null,
    ): StreamCompatibilityScore {
        val meta = stream.techMeta ?: StreamMetadataParser.parse(stream, runtimeSeconds)
        val url = stream.playableDirectUrl

        val languageScore = scoreLanguage(stream, meta, context)
        val (codecScore, codecWarning) = scoreCodec(meta, context.codecProfile)
        val (bandwidthScore, bandwidthWarning) = scoreBandwidth(stream, meta, context.network)
        val (healthScore, quarantined) = scoreHealth(url, context)
        val qualityScore = scoreQuality(meta, context.allowFourK)

        val total = languageScore + codecScore + bandwidthScore + healthScore + qualityScore
        return StreamCompatibilityScore(
            totalScore = total,
            languageScore = languageScore,
            codecScore = codecScore,
            bandwidthScore = bandwidthScore,
            healthScore = healthScore,
            qualityScore = qualityScore,
            isQuarantined = quarantined,
            bandwidthWarning = bandwidthWarning,
            codecWarning = codecWarning,
        )
    }

    fun rank(
        streams: List<StreamItem>,
        context: StreamRankingContext,
        runtimeSeconds: Long? = null,
    ): List<StreamItem> {
        if (streams.isEmpty()) return streams
        return streams
            .map { stream ->
                val meta = stream.techMeta ?: StreamMetadataParser.parse(stream, runtimeSeconds)
                val enriched = if (stream.techMeta == null) stream.copy(techMeta = meta) else stream
                val score = score(enriched, context, runtimeSeconds)
                enriched.copy(compatScore = score) to score
            }
            .sortedWith(
                compareBy<Pair<StreamItem, StreamCompatibilityScore>> { it.second.isQuarantined }
                    .thenByDescending { it.second.totalScore },
            )
            .map { it.first }
    }

    fun buildPreview(
        contentKey: String,
        streams: List<StreamItem>,
        context: StreamRankingContext,
        runtimeSeconds: Long? = null,
    ): CardStreamPreview? {
        val best = rank(streams, context, runtimeSeconds).firstOrNull() ?: return null
        val meta = best.techMeta ?: StreamMetadataParser.parse(best, runtimeSeconds)
        return CardStreamPreview(
            contentKey = contentKey,
            bestStreamUrl = best.playableDirectUrl,
            metadata = meta,
            score = best.compatScore,
            badgeLine = meta.toCardPreviewLine(),
            updatedAtMs = context.nowMs,
        )
    }

    private fun scoreLanguage(
        stream: StreamItem,
        meta: StreamTechMetadata,
        context: StreamRankingContext,
    ): Int {
        val preferredCodes = resolvePreferredAudioCodes(context.preferredAudioCode, context.secondaryAudioCode)
        val detectedCodes = meta.audioLanguages.map { it.lowercase() }.toSet()
        val matchIdx = preferredCodes.indexOfFirst { it in detectedCodes }
        val hasDualAudio = StreamLanguageOption.DUAL_AUDIO in detectStreamLanguages(stream)
        return when {
            matchIdx == 0 -> 40
            matchIdx == 1 -> 28
            matchIdx > 1 -> 20
            hasDualAudio -> 18
            else -> 0
        }
    }

    private fun scoreCodec(
        meta: StreamTechMetadata,
        profile: DeviceCodecProfile,
    ): Pair<Int, String?> {
        var score = 0
        var warning: String? = null

        when (meta.videoCodec) {
            StreamVideoCodec.UNKNOWN -> score += 8
            in profile.hwVideoCodecs -> score += 20
            in profile.swVideoCodecs -> {
                score += 8
                if (meta.qualityTier == StreamQualityTier.UHD_4K) {
                    score -= 10
                    warning = "4K ${meta.videoCodec.name} uses software decoding on this device."
                }
            }
            else -> {
                score -= 40
                warning = "${meta.videoCodec.name} video may not be supported on this device."
            }
        }

        if (meta.audioCodecs.isNotEmpty()) {
            val bestAudio = meta.audioCodecs.maxOf { codec ->
                when (codec) {
                    in profile.hwAudioCodecs -> 5
                    in profile.swAudioCodecs -> 3
                    StreamAudioCodec.UNKNOWN -> 2
                    else -> -25
                }
            }
            score += bestAudio
            if (bestAudio < 0 && warning == null) {
                warning = "Audio format may require fallback playback."
            }
        } else {
            score += 2
        }

        when (meta.hdr) {
            StreamHdrFormat.DOLBY_VISION -> {
                if (profile.supportsDolbyVision) {
                    score += 4
                } else {
                    score -= 15
                    if (warning == null) warning = "Dolby Vision not natively supported; may fall back."
                }
            }
            StreamHdrFormat.HDR10, StreamHdrFormat.HDR10_PLUS, StreamHdrFormat.HLG -> {
                score += if (profile.supports4kVideo) 2 else -2
            }
            StreamHdrFormat.SDR -> Unit
        }

        return score to warning
    }

    private fun scoreBandwidth(
        stream: StreamItem,
        meta: StreamTechMetadata,
        network: NetworkBandwidthSnapshot,
    ): Pair<Int, String?> {
        val effective = network.effectiveBandwidthMbps
        val bitrate = meta.estimatedBitrateMbps
        if (bitrate == null || bitrate <= 0.0) {
            return when {
                isFastLink(stream) && meta.qualityTier != StreamQualityTier.UHD_4K -> 6 to null
                isFastLink(stream) && network.isMetered -> -10 to "4K bitrate unknown on metered network."
                isFastLink(stream) -> 2 to null
                else -> -4 to null
            }
        }
        return when {
            bitrate <= effective * 0.80 -> 25 to null
            bitrate <= effective -> 12 to null
            bitrate <= effective * 1.25 -> -15 to "Close to your network speed (~${round1(bitrate)} Mbps)."
            else -> -45 to "May buffer on current network (~${round1(bitrate)} Mbps vs ~${round1(effective)} Mbps budget)."
        }
    }

    private fun scoreHealth(
        url: String?,
        context: StreamRankingContext,
    ): Pair<Int, Boolean> {
        if (url.isNullOrBlank()) return 0 to false
        if (context.isQuarantinedLookup(url, context.nowMs)) {
            return -100 to true
        }
        val urlRec = context.healthLookup(url)
        val hostRec = context.hostHealthLookup(url)
        var score = 0
        if (urlRec != null && urlRec.successCount > 0 && urlRec.consecutiveFailures == 0) {
            score += 15
        } else if (hostRec != null && hostRec.successCount > 0 && hostRec.consecutiveFailures == 0) {
            score += 5
        }
        val startup = urlRec?.avgStartupMs ?: hostRec?.avgStartupMs
        if (startup != null && startup in 1L..1_500L) {
            score += 4
        }
        return score to false
    }

    private fun scoreQuality(
        meta: StreamTechMetadata,
        allowFourK: Boolean,
    ): Int = when (meta.qualityTier) {
        StreamQualityTier.UHD_4K -> if (allowFourK) 12 else -25
        StreamQualityTier.FHD_1080P -> 10
        StreamQualityTier.HD_720P -> 6
        StreamQualityTier.SD -> 2
        StreamQualityTier.OTHER -> 0
    }

    private fun round1(value: Double): Double = kotlin.math.round(value * 10.0) / 10.0
}
