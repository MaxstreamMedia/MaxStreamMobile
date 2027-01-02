package com.nuvio.app.features.streams

internal actual object StreamPlatformCapabilities {
    actual fun readNetworkSnapshot(): NetworkBandwidthSnapshot =
        NetworkBandwidthSnapshot(transport = NetworkTransportKind.UNKNOWN, isMetered = false)

    actual fun readDeviceCodecProfile(engine: PlaybackEngineKind): DeviceCodecProfile =
        DeviceCodecProfile(
            engine = PlaybackEngineKind.LIBMPV,
            hwVideoCodecs = setOf(StreamVideoCodec.H264, StreamVideoCodec.HEVC, StreamVideoCodec.VP9),
            swVideoCodecs = setOf(StreamVideoCodec.H264, StreamVideoCodec.HEVC, StreamVideoCodec.VP9, StreamVideoCodec.AV1),
            supports4kVideo = true,
        )

    actual suspend fun fetchLightweightProbe(
        url: String,
        headers: Map<String, String>,
        containerHint: StreamContainer,
        runtimeSeconds: Long?,
    ): StreamProbeResult = StreamProbeResult(failureReason = "not_implemented_on_ios")
}
