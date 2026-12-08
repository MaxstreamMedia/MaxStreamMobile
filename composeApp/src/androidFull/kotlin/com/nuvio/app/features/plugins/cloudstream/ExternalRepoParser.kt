package com.nuvio.app.features.plugins.cloudstream

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

private const val TAG = "ExternalRepoParser"

@Serializable
internal data class ExternalRepoManifest(
    val name: String,
    val description: String? = null,
    val manifestVersion: Int = 1,
    val pluginLists: List<String> = emptyList(),
)

@Serializable
internal data class ExternalPluginEntry(
    val name: String,
    val internalName: String,
    val description: String? = null,
    val version: Int = 1,
    val apiVersion: Int = 1,
    val status: Int = 1,
    val authors: List<String>? = null,
    val tvTypes: List<String>? = null,
    val iconUrl: String? = null,
    val url: String,
    val fileSize: Long? = null,
    val repositoryUrl: String? = null,
    val language: String? = null,
)

internal data class ExternalRepoParseResult(
    val name: String,
    val description: String?,
    val plugins: List<ExternalPluginEntry>,
)

/**
 * Parses Cloudstream-compatible external extension repository formats:
 * 1. Repo manifest with `pluginLists` URLs pointing to separate plugins.json files.
 * 2. Direct plugins array (list of [ExternalPluginEntry]).
 */
internal object ExternalRepoParser {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    suspend fun tryParse(
        url: String,
        preFetchedBody: String? = null,
    ): ExternalRepoParseResult? = withContext(Dispatchers.IO) {
        val body = preFetchedBody ?: fetchBody(url) ?: return@withContext null
        val trimmed = body.trim()

        if (trimmed.contains("\"pluginLists\"")) {
            try {
                val manifest = json.decodeFromString<ExternalRepoManifest>(trimmed)
                if (manifest.pluginLists.isNotEmpty()) {
                    Log.d(TAG, "Parsed as repo manifest: ${manifest.name}, ${manifest.pluginLists.size} plugin lists")
                    val allPlugins = coroutineScope {
                        manifest.pluginLists.map { listUrl ->
                            async {
                                val resolvedUrl = resolveUrl(url, listUrl)
                                fetchPluginList(resolvedUrl) ?: emptyList()
                            }
                        }.awaitAll().flatten()
                    }
                    return@withContext ExternalRepoParseResult(
                        name = manifest.name,
                        description = manifest.description,
                        plugins = allPlugins,
                    )
                }
            } catch (e: Exception) {
                Log.d(TAG, "Not a repo manifest: ${e.message}")
            }
        }

        if (trimmed.startsWith("[")) {
            try {
                val plugins = json.decodeFromString<List<ExternalPluginEntry>>(trimmed)
                if (plugins.isNotEmpty() && plugins.first().internalName.isNotBlank()) {
                    Log.d(TAG, "Parsed as direct plugins list: ${plugins.size} plugins")
                    return@withContext ExternalRepoParseResult(
                        name = inferRepoName(url),
                        description = null,
                        plugins = plugins,
                    )
                }
            } catch (e: Exception) {
                Log.d(TAG, "Not a direct plugins list: ${e.message}")
            }
        }

        null
    }

    private suspend fun fetchPluginList(url: String): List<ExternalPluginEntry>? = withContext(Dispatchers.IO) {
        val body = fetchBody(url) ?: return@withContext null
        try {
            json.decodeFromString<List<ExternalPluginEntry>>(body.trim())
        } catch (e: Exception) {
            Log.e(TAG, "Failed to parse plugin list from $url: ${e.message}")
            null
        }
    }

    private fun fetchBody(url: String): String? {
        return try {
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", "MaxStream/1.0 NuvioMobile/1.0")
                .header("Cache-Control", "no-cache")
                .build()
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    Log.e(TAG, "HTTP ${response.code} for $url")
                    return null
                }
                response.body?.string()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to fetch $url: ${e.message}")
            null
        }
    }

    private fun resolveUrl(baseUrl: String, relativeUrl: String): String {
        if (relativeUrl.startsWith("http://") || relativeUrl.startsWith("https://")) {
            return relativeUrl
        }
        val base = baseUrl.substringBeforeLast("/")
        return "$base/${relativeUrl.trimStart('/')}"
    }

    private fun inferRepoName(url: String): String {
        val path = url.substringAfter("://").substringBefore("?")
        val segments = path.split("/").filter { it.isNotBlank() }
        return segments.lastOrNull()?.removeSuffix(".json") ?: "External Repository"
    }
}
