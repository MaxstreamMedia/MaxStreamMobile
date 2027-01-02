package com.nuvio.app.features.streams

import com.nuvio.app.features.player.MatroskaChapterParser
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class StreamMetadataParserTest {

    @Test
    fun parsesTier0CodecsHdrLanguagesAndEstimatedBitrate() {
        val stream = StreamItem(
            name = "Torrentio 1080p",
            title = "Movie.2026.1080p.WEB-DL.HEVC.HDR10.DDP5.1.Atmos.Hindi.English.ESub.3.6GB.mkv",
            url = "https://example.com/movie.mkv",
            addonName = "Torrentio",
            addonId = "addon:torrentio",
            behaviorHints = StreamBehaviorHints(
                filename = "Movie.2026.1080p.WEB-DL.HEVC.HDR10.DDP5.1.Atmos.Hindi.English.ESub.mkv",
                videoSize = 3_600_000_000L,
            ),
        )
        val runtimeSec = StreamMetadataParser.parseRuntimeSeconds("2h 0m")
        assertEquals(7200L, runtimeSec)

        val meta = StreamMetadataParser.parse(stream, runtimeSec)
        assertEquals(StreamQualityTier.FHD_1080P, meta.qualityTier)
        assertEquals(StreamVideoCodec.HEVC, meta.videoCodec)
        assertEquals(StreamHdrFormat.HDR10, meta.hdr)
        assertTrue(StreamAudioCodec.EAC3 in meta.audioCodecs)
        assertEquals(6, meta.audioChannels)
        assertTrue(meta.hasAtmos)
        assertTrue("hi" in meta.audioLanguages)
        assertTrue("en" in meta.audioLanguages)
        assertTrue("en" in meta.subtitleLanguages)
        assertEquals(StreamContainer.MKV, meta.container)
        // 3.6 GB * 8 / 7200 s = 4.0 Mbps
        assertEquals(4.0, meta.estimatedBitrateMbps)
        assertEquals("1080p • HDR • HI/EN • ~4.0 Mbps", meta.toCardPreviewLine())
    }

    @Test
    fun parsesHlsMasterPlaylist() {
        val playlist = """
            #EXTM3U
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="aud",NAME="Hindi",LANGUAGE="hi"
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="aud",NAME="English",LANGUAGE="en"
            #EXT-X-MEDIA:TYPE=SUBTITLES,GROUP-ID="sub",NAME="English",LANGUAGE="en"
            #EXT-X-STREAM-INF:BANDWIDTH=6500000,AVERAGE-BANDWIDTH=5200000,RESOLUTION=1920x1080,CODECS="hvc1.2.4.L120.B0,ec-3"
            1080p.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=2500000,RESOLUTION=1280x720,CODECS="avc1.64001f,mp4a.40.2"
            720p.m3u8
        """.trimIndent()

        val meta = HlsManifestProbeParser.parseMasterPlaylist(playlist, probedAtMs = 1234L)
        assertNotNull(meta)
        assertEquals(StreamProbeSource.HLS_PLAYLIST, meta.probeSource)
        assertEquals(StreamQualityTier.FHD_1080P, meta.qualityTier)
        assertEquals(1920, meta.width)
        assertEquals(1080, meta.height)
        assertEquals(StreamVideoCodec.HEVC, meta.videoCodec)
        assertTrue(StreamAudioCodec.EAC3 in meta.audioCodecs)
        assertTrue(StreamAudioCodec.AAC in meta.audioCodecs)
        assertEquals(listOf("hi", "en"), meta.audioLanguages)
        assertEquals(listOf("en"), meta.subtitleLanguages)
        assertEquals(5.2, meta.estimatedBitrateMbps)
    }

    @Test
    fun parsesMatroskaInfoAndTracksElements() {
        // Build minimal EBML Info (TimecodeScale=1_000_000, Duration=120_000.0 ms = 120 s)
        val infoPayload = ebmlElem(0x2AD7B1L, byteArrayOf(0x0F, 0x42, 0x40)) +
            ebmlElem(0x4489L, float64Bytes(120_000.0))
        val infoElem = ebmlElem(MatroskaTracksParser.ID_INFO, infoPayload)

        // Video track: H.265 1920x1080
        val videoNested = ebmlElem(0xB0L, byteArrayOf(0x07, 0x80.toByte())) +
            ebmlElem(0xBAL, byteArrayOf(0x04, 0x38))
        val videoEntry = ebmlElem(
            0xAEL,
            ebmlElem(0x83L, byteArrayOf(1)) +
                ebmlElem(0x86L, "V_MPEGH/ISO/HEVC".encodeToByteArray()) +
                ebmlElem(0xE0L, videoNested),
        )
        // Audio track: EAC3 5.1 Hindi
        val audioNested = ebmlElem(0x9FL, byteArrayOf(6))
        val audioEntry = ebmlElem(
            0xAEL,
            ebmlElem(0x83L, byteArrayOf(2)) +
                ebmlElem(0x86L, "A_EAC3".encodeToByteArray()) +
                ebmlElem(0x22B59CL, "hin".encodeToByteArray()) +
                ebmlElem(0xE1L, audioNested),
        )
        // Subtitle track: English
        val subEntry = ebmlElem(
            0xAEL,
            ebmlElem(0x83L, byteArrayOf(17)) +
                ebmlElem(0x22B59DL, "en".encodeToByteArray()),
        )
        val tracksElem = ebmlElem(MatroskaTracksParser.ID_TRACKS, videoEntry + audioEntry + subEntry)

        // 150 MB over 120 s = 10.0 Mbps
        val meta = MatroskaTracksParser.parse(infoElem, tracksElem, totalBytes = 150_000_000L, probedAtMs = 999L)
        assertNotNull(meta)
        assertEquals(StreamProbeSource.RANGE_MKV, meta.probeSource)
        assertEquals(StreamVideoCodec.HEVC, meta.videoCodec)
        assertEquals(1920, meta.width)
        assertEquals(1080, meta.height)
        assertEquals(setOf(StreamAudioCodec.EAC3), meta.audioCodecs)
        assertEquals(6, meta.audioChannels)
        assertEquals(listOf("hi"), meta.audioLanguages)
        assertEquals(listOf("en"), meta.subtitleLanguages)
        assertEquals(10.0, meta.estimatedBitrateMbps)
        assertNotNull(MatroskaChapterParser.readElement(tracksElem, 0L))
    }

    private fun ebmlElem(id: Long, payload: ByteArray): ByteArray {
        val idBytes = when {
            id <= 0xFFL -> byteArrayOf(id.toByte())
            id <= 0xFFFFL -> byteArrayOf((id shr 8).toByte(), id.toByte())
            id <= 0xFFFFFFL -> byteArrayOf((id shr 16).toByte(), (id shr 8).toByte(), id.toByte())
            else -> byteArrayOf((id shr 24).toByte(), (id shr 16).toByte(), (id shr 8).toByte(), id.toByte())
        }
        val size = payload.size
        val sizeBytes = if (size < 127) {
            byteArrayOf((0x80 or size).toByte())
        } else {
            byteArrayOf((0x40 or (size shr 8)).toByte(), (size and 0xFF).toByte())
        }
        return idBytes + sizeBytes + payload
    }

    private fun float64Bytes(value: Double): ByteArray {
        val bits = value.toBits()
        return ByteArray(8) { idx -> ((bits shr ((7 - idx) * 8)) and 0xFFL).toByte() }
    }
}
