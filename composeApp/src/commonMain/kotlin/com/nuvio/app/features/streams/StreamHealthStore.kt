package com.nuvio.app.features.streams

import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * General HTTP/provider stream health and quarantine store.
 * Persists a compact capped JSON map inside [StreamLinkCacheStorage] so no extra
 * platform storage files are required.
 */
object StreamHealthStore {
    private const val STORAGE_KEY = "stream_health_v1"
    private const val MAX_ENTRIES = 300
    private const val RETENTION_MS = 7L * 24L * 60L * 60L * 1000L
    private const val URL_QUARANTINE_MS = 30L * 60L * 1000L
    private const val HOST_COOLDOWN_MS = 10L * 60L * 1000L
    private const val HARD_FAILURE_STATUSES_START = 403
    private val HARD_FAILURE_CODES = setOf(403, 404, 410, 451)

    private val json = Json { ignoreUnknownKeys = true }
    private var loaded = false
    private val entries = LinkedHashMap<String, StreamHealthRecord>()
    private val lock = SynchronizedObject()

    private fun ensureLoaded() {
        if (loaded) return
        loaded = true
        val raw = runCatching { StreamLinkCacheStorage.loadEntry(STORAGE_KEY) }.getOrNull() ?: return
        val decoded = runCatching {
            json.decodeFromString<Map<String, StreamHealthRecord>>(raw)
        }.getOrNull() ?: return
        entries.clear()
        entries.putAll(decoded)
    }

    private fun persistLocked(nowMs: Long) {
        entries.entries.removeAll { nowMs - it.value.lastUpdatedMs > RETENTION_MS }
        while (entries.size > MAX_ENTRIES) {
            val oldest = entries.entries.minByOrNull { it.value.lastUpdatedMs }?.key ?: break
            entries.remove(oldest)
        }
        runCatching {
            StreamLinkCacheStorage.saveEntry(STORAGE_KEY, json.encodeToString(entries.toMap()))
        }
    }

    fun recordSuccess(
        url: String,
        httpStatus: Int? = 200,
        startupMs: Long? = null,
        measuredMbps: Double? = null,
        nowMs: Long = epochMs(),
    ) = synchronized(lock) {
        ensureLoaded()
        val urlKey = urlKey(url)
        val host = extractHost(url)
        updateSuccessLocked(urlKey, host, httpStatus, startupMs, measuredMbps, nowMs)
        if (host != null) {
            updateSuccessLocked("host|$host", host, httpStatus, startupMs, measuredMbps, nowMs)
        }
        persistLocked(nowMs)
    }

    fun recordFailure(
        url: String,
        httpStatus: Int? = null,
        nowMs: Long = epochMs(),
    ) = synchronized(lock) {
        ensureLoaded()
        val urlKey = urlKey(url)
        val host = extractHost(url)
        val hardFailure = httpStatus != null && httpStatus in HARD_FAILURE_CODES

        val prevUrl = entries[urlKey] ?: StreamHealthRecord(key = urlKey, host = host)
        val nextConsec = prevUrl.consecutiveFailures + 1
        val quarantineUntil = if (hardFailure || nextConsec >= 2) nowMs + URL_QUARANTINE_MS else prevUrl.quarantineUntilMs
        entries[urlKey] = prevUrl.copy(
            failCount = prevUrl.failCount + 1,
            consecutiveFailures = nextConsec,
            lastHttpStatus = httpStatus ?: prevUrl.lastHttpStatus,
            quarantineUntilMs = quarantineUntil,
            lastUpdatedMs = nowMs,
        )

        if (host != null && httpStatus != 404) {
            val hostKey = "host|$host"
            val prevHost = entries[hostKey] ?: StreamHealthRecord(key = hostKey, host = host)
            val hostConsec = prevHost.consecutiveFailures + 1
            val hostQuarantine = if (hostConsec >= 4 && httpStatus != HARD_FAILURE_STATUSES_START) {
                nowMs + HOST_COOLDOWN_MS
            } else {
                prevHost.quarantineUntilMs
            }
            entries[hostKey] = prevHost.copy(
                failCount = prevHost.failCount + 1,
                consecutiveFailures = hostConsec,
                lastHttpStatus = httpStatus ?: prevHost.lastHttpStatus,
                quarantineUntilMs = hostQuarantine,
                lastUpdatedMs = nowMs,
            )
        }
        persistLocked(nowMs)
    }

    fun urlRecord(url: String): StreamHealthRecord? = synchronized(lock) {
        ensureLoaded()
        entries[urlKey(url)]
    }

    fun hostRecord(url: String): StreamHealthRecord? = synchronized(lock) {
        ensureLoaded()
        val host = extractHost(url) ?: return@synchronized null
        entries["host|$host"]
    }

    fun isQuarantined(url: String, nowMs: Long = epochMs()): Boolean = synchronized(lock) {
        ensureLoaded()
        val u = entries[urlKey(url)]
        if (u != null && u.isQuarantined(nowMs)) return@synchronized true
        val host = extractHost(url) ?: return@synchronized false
        entries["host|$host"]?.isQuarantined(nowMs) == true
    }

    internal fun clearForTest() = synchronized(lock) {
        loaded = true
        entries.clear()
    }

    private fun updateSuccessLocked(
        key: String,
        host: String?,
        httpStatus: Int?,
        startupMs: Long?,
        measuredMbps: Double?,
        nowMs: Long,
    ) {
        val prev = entries[key] ?: StreamHealthRecord(key = key, host = host)
        val nextStartup = when {
            startupMs == null || startupMs <= 0L -> prev.avgStartupMs
            prev.avgStartupMs == null -> startupMs
            else -> ((prev.avgStartupMs * 7L) + (startupMs * 3L)) / 10L
        }
        val nextMbps = when {
            measuredMbps == null || measuredMbps <= 0.0 -> prev.ewmaMbps
            prev.ewmaMbps == null -> measuredMbps
            else -> prev.ewmaMbps * 0.7 + measuredMbps * 0.3
        }
        entries[key] = prev.copy(
            successCount = prev.successCount + 1,
            consecutiveFailures = 0,
            lastHttpStatus = httpStatus ?: prev.lastHttpStatus,
            avgStartupMs = nextStartup,
            ewmaMbps = nextMbps,
            quarantineUntilMs = 0L,
            lastUpdatedMs = nowMs,
        )
    }

    internal fun urlKey(url: String): String {
        val canonical = url.trim().lowercase().substringBefore('#')
        val hash = canonical.fold(0L) { acc, c -> acc * 31 + c.code }.toULong()
        return "u|$hash"
    }

    internal fun extractHost(url: String): String? {
        val afterScheme = url.trim().substringAfter("://", "")
        if (afterScheme.isEmpty()) return null
        return afterScheme.substringBefore('/').substringBefore('?').substringBefore(':').lowercase()
            .takeIf { it.isNotBlank() }
    }
}
