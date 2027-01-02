package com.nuvio.app.features.streams

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.concurrent.Volatile

data class StreamProbeResult(
    val metadata: StreamTechMetadata? = null,
    val httpStatus: Int? = null,
    val measuredBytes: Long = 0L,
    val elapsedMs: Long = 0L,
    val failureReason: String? = null,
)

internal expect object StreamPlatformCapabilities {
    fun readNetworkSnapshot(): NetworkBandwidthSnapshot
    fun readDeviceCodecProfile(engine: PlaybackEngineKind): DeviceCodecProfile
    suspend fun fetchLightweightProbe(
        url: String,
        headers: Map<String, String>,
        containerHint: StreamContainer,
        runtimeSeconds: Long?,
    ): StreamProbeResult
}

/**
 * Combines OS network link info (ConnectivityManager on Android) with an EWMA of
 * recent real HTTP transfer throughput to compute [effectiveBandwidthMbps].
 */
object NetworkBandwidthMonitor {
    private const val EWMA_ALPHA = 0.30
    private val _snapshot = MutableStateFlow(NetworkBandwidthSnapshot())
    val snapshot: StateFlow<NetworkBandwidthSnapshot> = _snapshot.asStateFlow()

    @Volatile
    private var measuredEwmaMbps: Double? = null

    fun refresh(): NetworkBandwidthSnapshot {
        val os = StreamPlatformCapabilities.readNetworkSnapshot()
        val combined = os.copy(
            measuredEwmaMbps = measuredEwmaMbps ?: os.measuredEwmaMbps,
            updatedAtMs = epochMs(),
        )
        _snapshot.value = combined
        return combined
    }

    fun current(): NetworkBandwidthSnapshot =
        if (_snapshot.value.updatedAtMs == 0L) refresh() else _snapshot.value

    fun recordThroughputSample(bytesTransferred: Long, elapsedMs: Long) {
        if (bytesTransferred < 32L * 1024L || elapsedMs < 40L) return
        val sampleMbps = (bytesTransferred.toDouble() * 8.0) / (elapsedMs.toDouble() * 1_000.0)
        if (!sampleMbps.isFinite() || sampleMbps !in 0.1..1_000.0) return
        val previous = measuredEwmaMbps
        measuredEwmaMbps = if (previous == null) sampleMbps else (EWMA_ALPHA * sampleMbps + (1.0 - EWMA_ALPHA) * previous)
        refresh()
    }

    internal fun resetForTest() {
        measuredEwmaMbps = null
        _snapshot.value = NetworkBandwidthSnapshot()
    }
}

object DeviceCodecCapabilityProvider {
    private val cachedProfiles = mutableMapOf<PlaybackEngineKind, DeviceCodecProfile>()

    fun profileFor(engine: PlaybackEngineKind): DeviceCodecProfile =
        cachedProfiles.getOrPut(engine) {
            StreamPlatformCapabilities.readDeviceCodecProfile(engine)
        }
}
