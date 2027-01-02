package com.nuvio.app.features.streams

import android.content.Context
import android.media.MediaCodecList
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.nuvio.app.core.network.IPv4FirstDns
import com.nuvio.app.features.player.MatroskaChapterParser
import com.nuvio.app.features.player.PlayerPlaybackNetworking
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

internal actual object StreamPlatformCapabilities {
    private const val CONNECT_TIMEOUT_SEC = 3L
    private const val READ_TIMEOUT_SEC = 4L
    private const val TOTAL_PROBE_TIMEOUT_MS = 5_000L
    private const val HLS_OR_HEADER_BYTES = 64 * 1024
    private const val MKV_INITIAL_BYTES = 256 * 1024
    private const val MKV_MAX_ELEMENT_BYTES = 256 * 1024

    @Volatile
    private var appContext: Context? = null

    private val probeHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .dns(IPv4FirstDns())
            .connectTimeout(CONNECT_TIMEOUT_SEC, TimeUnit.SECONDS)
            .readTimeout(READ_TIMEOUT_SEC, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .addInterceptor(PlayerPlaybackNetworking.userAgentFallbackInterceptor)
            .build()
    }

    fun initialize(context: Context) {
        appContext = context.applicationContext
        runCatching { NetworkBandwidthMonitor.refresh() }
    }

    actual fun readNetworkSnapshot(): NetworkBandwidthSnapshot {
        val ctx = appContext ?: return NetworkBandwidthSnapshot()
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return NetworkBandwidthSnapshot()
        val activeNetwork = cm.activeNetwork
        val caps = activeNetwork?.let { runCatching { cm.getNetworkCapabilities(it) }.getOrNull() }
        val isMetered = runCatching { cm.isActiveNetworkMetered }.getOrDefault(false)
        val transport = when {
            caps == null -> NetworkTransportKind.UNKNOWN
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> NetworkTransportKind.ETHERNET
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> NetworkTransportKind.WIFI
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> NetworkTransportKind.CELLULAR
            else -> NetworkTransportKind.UNKNOWN
        }
        val downstreamMbps = caps?.linkDownstreamBandwidthKbps
            ?.takeIf { it > 0 }
            ?.let { it / 1000.0 }
        return NetworkBandwidthSnapshot(
            transport = transport,
            isMetered = isMetered,
            linkDownstreamMbps = downstreamMbps,
            updatedAtMs = epochMs(),
        )
    }

    actual fun readDeviceCodecProfile(engine: PlaybackEngineKind): DeviceCodecProfile {
        val hwVideo = LinkedHashSet<StreamVideoCodec>()
        val swVideo = LinkedHashSet<StreamVideoCodec>()
        val hwAudio = LinkedHashSet<StreamAudioCodec>()
        var supportsDv = false
        var supports4k = false

        runCatching {
            val codecList = MediaCodecList(MediaCodecList.REGULAR_CODECS)
            for (info in codecList.codecInfos) {
                if (info.isEncoder) continue
                val isSoftware = info.name.startsWith("OMX.google.", ignoreCase = true) ||
                    info.name.startsWith("c2.android.", ignoreCase = true)
                for (rawMime in info.supportedTypes) {
                    val mime = rawMime.lowercase()
                    when (mime) {
                        "video/avc" -> if (isSoftware) swVideo += StreamVideoCodec.H264 else hwVideo += StreamVideoCodec.H264
                        "video/hevc" -> {
                            if (isSoftware) swVideo += StreamVideoCodec.HEVC else hwVideo += StreamVideoCodec.HEVC
                            if (!isSoftware && !supports4k) {
                                supports4k = runCatching {
                                    info.getCapabilitiesForType(rawMime).videoCapabilities?.isSizeSupported(3840, 2160) == true
                                }.getOrDefault(false)
                            }
                        }
                        "video/x-vnd.on2.vp9" -> if (isSoftware) swVideo += StreamVideoCodec.VP9 else hwVideo += StreamVideoCodec.VP9
                        "video/av01" -> if (isSoftware) swVideo += StreamVideoCodec.AV1 else hwVideo += StreamVideoCodec.AV1
                        "video/dolby-vision" -> if (!isSoftware) supportsDv = true
                        "audio/mp4a-latm" -> if (!isSoftware) hwAudio += StreamAudioCodec.AAC
                        "audio/mpeg" -> if (!isSoftware) hwAudio += StreamAudioCodec.MP3
                        "audio/ac3" -> if (!isSoftware) hwAudio += StreamAudioCodec.AC3
                        "audio/eac3" -> if (!isSoftware) hwAudio += StreamAudioCodec.EAC3
                        "audio/opus" -> if (!isSoftware) hwAudio += StreamAudioCodec.OPUS
                        "audio/flac" -> if (!isSoftware) hwAudio += StreamAudioCodec.FLAC
                        "audio/vnd.dts" -> if (!isSoftware) hwAudio += StreamAudioCodec.DTS
                        "audio/vnd.dts.hd" -> if (!isSoftware) hwAudio += StreamAudioCodec.DTS_HD
                        "audio/true-hd" -> if (!isSoftware) hwAudio += StreamAudioCodec.TRUEHD
                    }
                }
            }
        }

        val fullSwAudio = setOf(
            StreamAudioCodec.AAC,
            StreamAudioCodec.MP3,
            StreamAudioCodec.OPUS,
            StreamAudioCodec.AC3,
            StreamAudioCodec.EAC3,
            StreamAudioCodec.DTS,
            StreamAudioCodec.DTS_HD,
            StreamAudioCodec.TRUEHD,
            StreamAudioCodec.FLAC,
        )
        val effectiveSwVideo = if (engine == PlaybackEngineKind.LIBMPV) {
            setOf(
                StreamVideoCodec.H264,
                StreamVideoCodec.HEVC,
                StreamVideoCodec.VP9,
                StreamVideoCodec.AV1,
                StreamVideoCodec.MPEG2,
            )
        } else {
            swVideo
        }

        return DeviceCodecProfile(
            engine = engine,
            hwVideoCodecs = hwVideo.ifEmpty { setOf(StreamVideoCodec.H264, StreamVideoCodec.HEVC) },
            swVideoCodecs = effectiveSwVideo,
            supportsDolbyVision = supportsDv,
            supports4kVideo = supports4k,
            hwAudioCodecs = hwAudio.ifEmpty { setOf(StreamAudioCodec.AAC, StreamAudioCodec.MP3) },
            swAudioCodecs = fullSwAudio,
        )
    }

    actual suspend fun fetchLightweightProbe(
        url: String,
        headers: Map<String, String>,
        containerHint: StreamContainer,
        runtimeSeconds: Long?,
    ): StreamProbeResult = withContext(Dispatchers.IO) {
        if (!url.startsWith("http://", ignoreCase = true) && !url.startsWith("https://", ignoreCase = true)) {
            return@withContext StreamProbeResult(failureReason = "unsupported_scheme")
        }
        val startNs = System.nanoTime()
        val result = withTimeoutOrNull(TOTAL_PROBE_TIMEOUT_MS) {
            when (containerHint) {
                StreamContainer.HLS -> probeHls(url, headers)
                StreamContainer.MKV, StreamContainer.WEBM -> probeMkvOrRange(url, headers, runtimeSeconds)
                else -> probeMkvOrRange(url, headers, runtimeSeconds, initialLength = HLS_OR_HEADER_BYTES)
            }
        } ?: StreamProbeResult(failureReason = "timeout")
        val elapsedMs = ((System.nanoTime() - startNs) / 1_000_000L).coerceAtLeast(1L)
        result.copy(elapsedMs = elapsedMs)
    }

    private suspend fun probeHls(url: String, headers: Map<String, String>): StreamProbeResult {
        val fetched = executeGet(url, headers, maxBytes = HLS_OR_HEADER_BYTES, rangeStart = null)
            ?: return StreamProbeResult(failureReason = "io_error")
        if (fetched.status !in 200..299) {
            return StreamProbeResult(httpStatus = fetched.status, failureReason = "http_${fetched.status}")
        }
        val text = fetched.bytes.decodeToString()
        val parsed = HlsManifestProbeParser.parseMasterPlaylist(text, probedAtMs = epochMs())
        return StreamProbeResult(
            metadata = parsed,
            httpStatus = fetched.status,
            measuredBytes = fetched.bytes.size.toLong(),
        )
    }

    private suspend fun probeMkvOrRange(
        url: String,
        headers: Map<String, String>,
        runtimeSeconds: Long?,
        initialLength: Int = MKV_INITIAL_BYTES,
    ): StreamProbeResult {
        val first = executeGet(url, headers, maxBytes = initialLength, rangeStart = 0L)
            ?: return StreamProbeResult(failureReason = "io_error")
        if (first.status == 405 || first.status == 416 || first.status == 400) {
            val headResp = executeHead(url, headers) ?: return StreamProbeResult(httpStatus = first.status, failureReason = "http_${first.status}")
            val total = headResp.totalBytes
            val bitrate = if (total != null && runtimeSeconds != null) computeBitrateMbps(total, runtimeSeconds) else null
            return StreamProbeResult(
                metadata = StreamTechMetadata(
                    totalBytes = total,
                    durationMs = runtimeSeconds?.times(1000L),
                    estimatedBitrateMbps = bitrate,
                    supportsRange = headResp.supportsRange,
                    probeSource = StreamProbeSource.HTTP_HEADER,
                    probedAtMs = epochMs(),
                ),
                httpStatus = headResp.status,
            )
        }
        if (first.status !in listOf(200, 206)) {
            return StreamProbeResult(httpStatus = first.status, failureReason = "http_${first.status}")
        }

        val totalBytes = first.totalBytes
        val supportsRange = first.status == 206 || first.supportsRange
        val bytes = first.bytes
        val looksLikeHls = bytes.size >= 7 && bytes.decodeToString(0, minOf(bytes.size, 64)).contains("#EXTM3U")
        if (looksLikeHls) {
            val parsed = HlsManifestProbeParser.parseMasterPlaylist(bytes.decodeToString(), probedAtMs = epochMs())
            return StreamProbeResult(
                metadata = parsed,
                httpStatus = first.status,
                measuredBytes = bytes.size.toLong(),
            )
        }

        var measured = bytes.size.toLong()
        val sections = MatroskaTracksParser.findSections(bytes)
        if (sections != null) {
            val infoSlice = sections.infoPosition?.let { pos -> sliceIfContained(bytes, pos, MKV_MAX_ELEMENT_BYTES) }
            var tracksSlice = sections.tracksPosition?.let { pos -> sliceIfContained(bytes, pos, MKV_MAX_ELEMENT_BYTES) }
            // Single optional follow-up Range request if Tracks wasn't in the initial 256 KB slice.
            if (tracksSlice == null && supportsRange && sections.tracksPosition != null) {
                val follow = executeGet(
                    url = first.resolvedUrl ?: url,
                    headers = headers,
                    maxBytes = MKV_MAX_ELEMENT_BYTES,
                    rangeStart = sections.tracksPosition,
                )
                if (follow != null && follow.status == 206) {
                    measured += follow.bytes.size.toLong()
                    tracksSlice = sliceIfContained(follow.bytes, 0L, MKV_MAX_ELEMENT_BYTES)
                }
            }
            val parsed = MatroskaTracksParser.parse(
                infoElementBytes = infoSlice,
                tracksElementBytes = tracksSlice,
                totalBytes = totalBytes,
                probedAtMs = epochMs(),
            )
            if (parsed != null) {
                val effectiveBitrate = parsed.estimatedBitrateMbps
                    ?: if (totalBytes != null && runtimeSeconds != null) computeBitrateMbps(totalBytes, runtimeSeconds) else null
                return StreamProbeResult(
                    metadata = parsed.copy(
                        supportsRange = supportsRange,
                        estimatedBitrateMbps = effectiveBitrate,
                    ),
                    httpStatus = first.status,
                    measuredBytes = measured,
                )
            }
        }

        val bitrate = if (totalBytes != null && runtimeSeconds != null) computeBitrateMbps(totalBytes, runtimeSeconds) else null
        return StreamProbeResult(
            metadata = StreamTechMetadata(
                container = detectContainerFromContentType(first.contentType),
                totalBytes = totalBytes,
                durationMs = runtimeSeconds?.times(1000L),
                estimatedBitrateMbps = bitrate,
                supportsRange = supportsRange,
                probeSource = StreamProbeSource.HTTP_HEADER,
                probedAtMs = epochMs(),
            ),
            httpStatus = first.status,
            measuredBytes = measured,
        )
    }

    private fun sliceIfContained(bytes: ByteArray, offset: Long, maxBytes: Int): ByteArray? {
        val elem = MatroskaChapterParser.readElement(bytes, offset) ?: return null
        if (elem.unknownSize) return null
        val total = elem.headerSize + elem.dataSize
        if (total <= 0L || total > maxBytes) return null
        val end = offset + total
        if (end > bytes.size) return null
        return bytes.copyOfRange(offset.toInt(), end.toInt())
    }

    private fun detectContainerFromContentType(contentType: String?): StreamContainer {
        val ct = contentType?.lowercase().orEmpty()
        return when {
            ct.contains("mpegurl") -> StreamContainer.HLS
            ct.contains("dash+xml") -> StreamContainer.DASH
            ct.contains("matroska") -> StreamContainer.MKV
            ct.contains("webm") -> StreamContainer.WEBM
            ct.contains("mp4") -> StreamContainer.MP4
            else -> StreamContainer.UNKNOWN
        }
    }

    private data class HttpSlice(
        val status: Int,
        val bytes: ByteArray,
        val totalBytes: Long?,
        val supportsRange: Boolean,
        val contentType: String?,
        val resolvedUrl: String?,
    )

    private data class HeadResult(
        val status: Int,
        val totalBytes: Long?,
        val supportsRange: Boolean,
    )

    private suspend fun executeGet(
        url: String,
        headers: Map<String, String>,
        maxBytes: Int,
        rangeStart: Long?,
    ): HttpSlice? {
        val req = Request.Builder()
            .url(url)
            .header("Accept-Encoding", "identity")
            .apply {
                if (rangeStart != null) {
                    header("Range", "bytes=$rangeStart-${rangeStart + maxBytes - 1}")
                }
                if (headers.keys.none { it.equals("User-Agent", ignoreCase = true) }) {
                    header("User-Agent", PlayerPlaybackNetworking.DEFAULT_USER_AGENT)
                }
                headers.forEach { (k, v) ->
                    if (!k.equals("Range", ignoreCase = true) && !k.equals("Accept-Encoding", ignoreCase = true)) {
                        header(k, v)
                    }
                }
            }
            .build()
        val call = probeHttpClient.newCall(req)
        return suspendCancellableCoroutine { cont ->
            cont.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (cont.isActive) cont.resume(null)
                }

                override fun onResponse(call: Call, response: Response) {
                    val out = runCatching {
                        response.use { res ->
                            val total = parseContentRangeTotal(res.header("Content-Range"))
                                ?: res.header("Content-Length")?.toLongOrNull()?.takeIf { res.code == 200 && it > 0L }
                            val acceptRanges = res.header("Accept-Ranges")?.equals("bytes", ignoreCase = true) == true
                            val bytes = if (res.code in listOf(200, 206)) {
                                res.body?.byteStream()?.use { it.readUpTo(maxBytes) } ?: ByteArray(0)
                            } else {
                                ByteArray(0)
                            }
                            HttpSlice(
                                status = res.code,
                                bytes = bytes,
                                totalBytes = total,
                                supportsRange = res.code == 206 || acceptRanges,
                                contentType = res.header("Content-Type"),
                                resolvedUrl = res.request.url.toString(),
                            )
                        }
                    }.getOrNull()
                    if (cont.isActive) cont.resume(out)
                }
            })
        }
    }

    private suspend fun executeHead(url: String, headers: Map<String, String>): HeadResult? {
        val req = Request.Builder()
            .url(url)
            .head()
            .apply {
                if (headers.keys.none { it.equals("User-Agent", ignoreCase = true) }) {
                    header("User-Agent", PlayerPlaybackNetworking.DEFAULT_USER_AGENT)
                }
                headers.forEach { (k, v) -> header(k, v) }
            }
            .build()
        val call = probeHttpClient.newCall(req)
        return suspendCancellableCoroutine { cont ->
            cont.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (cont.isActive) cont.resume(null)
                }

                override fun onResponse(call: Call, response: Response) {
                    val out = runCatching {
                        response.use { res ->
                            HeadResult(
                                status = res.code,
                                totalBytes = res.header("Content-Length")?.toLongOrNull()?.takeIf { it > 0L },
                                supportsRange = res.header("Accept-Ranges")?.equals("bytes", ignoreCase = true) == true,
                            )
                        }
                    }.getOrNull()
                    if (cont.isActive) cont.resume(out)
                }
            })
        }
    }

    private fun parseContentRangeTotal(header: String?): Long? {
        if (header.isNullOrBlank()) return null
        val slash = header.substringAfterLast('/', "").trim()
        if (slash == "*" || slash.isEmpty()) return null
        return slash.toLongOrNull()?.takeIf { it > 0L }
    }

    private fun InputStream.readUpTo(maxBytes: Int): ByteArray {
        val buf = ByteArray(maxBytes)
        var off = 0
        while (off < maxBytes) {
            val read = read(buf, off, maxBytes - off)
            if (read < 0) break
            off += read
        }
        return if (off == buf.size) buf else buf.copyOf(off)
    }
}
