package com.nuvio.app.features.plugins.cloudstream

import android.content.Context
import android.os.Build
import android.util.Log
import com.lagradost.cloudstream3.APIHolder
import com.lagradost.cloudstream3.AcraApplication
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.app
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin
import com.lagradost.cloudstream3.utils.ExtractorApi
import com.lagradost.cloudstream3.utils.extractorApis
import com.lagradost.nicehttp.ignoreAllSSLErrors
import com.nuvio.app.core.network.IPv4FirstDns
import com.nuvio.app.features.plugins.PluginStorage
import dalvik.system.DexClassLoader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Cache
import okhttp3.OkHttpClient
import okhttp3.Request
import org.conscrypt.Conscrypt
import org.json.JSONObject
import java.io.File
import java.security.Security
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.zip.ZipFile

private const val TAG = "ExternalExtensionLoader"
private const val MAX_DEX_SIZE = 10 * 1024 * 1024L

private fun looksLikePlugin(instance: Any): Boolean {
    val clazz = instance.javaClass
    val hasLoad = clazz.methods.any { it.name == "load" && it.parameterCount <= 1 }
    val hasRegisteredAPIs = try {
        clazz.getMethod("getRegisteredMainAPIs")
        true
    } catch (_: NoSuchMethodException) {
        false
    }
    return hasLoad || hasRegisteredAPIs
}

private class ReflectivePluginWrapper(private val foreignInstance: Any) : Plugin() {
    override fun load(activity: android.app.Activity?) {
        load(activity as? Context ?: AcraApplication.context ?: return)
    }

    override fun load(context: Context) {
        val providersBefore = synchronized(APIHolder.allProviders) {
            APIHolder.allProviders.toList()
        }
        val extractorsBefore = extractorApis.toList()

        val clazz = foreignInstance.javaClass
        try {
            val m = clazz.getMethod("load", Context::class.java)
            m.invoke(foreignInstance, context)
        } catch (e: java.lang.reflect.InvocationTargetException) {
            if (e.cause is ClassCastException) {
                try {
                    val m = clazz.getMethod("load", android.app.Activity::class.java)
                    m.invoke(foreignInstance, null)
                } catch (e2: Exception) {
                    Log.w(TAG, "ReflectivePluginWrapper: load(Activity) failed: ${e2.message}")
                }
            } else {
                Log.w(TAG, "ReflectivePluginWrapper: load(Context) threw: ${e.cause?.message ?: e.message}")
            }
        } catch (_: NoSuchMethodException) {
            try {
                val m = clazz.getMethod("load", android.app.Activity::class.java)
                m.invoke(foreignInstance, null)
            } catch (_: NoSuchMethodException) {
                try {
                    val m = clazz.getMethod("load")
                    m.invoke(foreignInstance)
                } catch (e: Exception) {
                    Log.w(TAG, "ReflectivePluginWrapper: load() failed: ${e.message}")
                }
            } catch (e: Exception) {
                Log.w(TAG, "ReflectivePluginWrapper: load(Activity) failed: ${e.message}")
            }
        } catch (e: Exception) {
            Log.w(TAG, "ReflectivePluginWrapper: load() failed: ${e.message}")
        }

        try {
            val getter = clazz.getMethod("getRegisteredMainAPIs")
            @Suppress("UNCHECKED_CAST")
            val apis = getter.invoke(foreignInstance) as? List<MainAPI> ?: emptyList()
            apis.forEach { registerMainAPI(it) }
        } catch (_: Exception) {
            val newProviders = synchronized(APIHolder.allProviders) {
                APIHolder.allProviders.toList()
            } - providersBefore.toSet()
            newProviders.forEach { registerMainAPI(it) }
        }

        try {
            val getter = clazz.getMethod("getRegisteredExtractorAPIs")
            @Suppress("UNCHECKED_CAST")
            val extractors = getter.invoke(foreignInstance) as? List<ExtractorApi> ?: emptyList()
            extractors.forEach { registerExtractorAPI(it) }
        } catch (_: Exception) {
            val newExtractors = extractorApis.toList() - extractorsBefore.toSet()
            newExtractors.forEach { registerExtractorAPI(it) }
        }
    }
}

/**
 * Downloads, loads, and caches DEX-based external extensions (.cs3 files).
 */
internal object ExternalExtensionLoader {
    @Volatile
    private var cloudstreamInitialized = false

    private val httpClient = OkHttpClient.Builder()
        .dns(IPv4FirstDns())
        .connectTimeout(60, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val apiCache = ConcurrentHashMap<String, MainAPI>()
    private val classLoaderCache = ConcurrentHashMap<String, DexClassLoader>()
    private val extractorPreloadedIds = java.util.Collections.synchronizedSet(mutableSetOf<String>())

    private fun requireContext(): Context =
        PluginStorage.appContext
            ?: error("PluginStorage.appContext is not initialized")

    private fun extensionsDir(context: Context): File =
        File(context.filesDir, "cs_extensions").also { it.mkdirs() }

    private fun codeCacheDir(context: Context): File =
        File(context.codeCacheDir, "cs_dex_cache").also { it.mkdirs() }

    private fun safeFileName(scraperId: String): String =
        scraperId.replace(':', '_').replace('/', '_')

    internal fun ensureCloudstreamInitialized() {
        if (cloudstreamInitialized) return
        val context = PluginStorage.appContext ?: return
        synchronized(this) {
            if (cloudstreamInitialized) return
            try {
                Security.insertProviderAt(Conscrypt.newProvider(), 1)
            } catch (e: Exception) {
                Log.w(TAG, "Failed to install Conscrypt: ${e.message}")
            }
            AcraApplication.context = context
            try {
                app.baseClient = OkHttpClient.Builder()
                    .dns(IPv4FirstDns())
                    .connectTimeout(30, TimeUnit.SECONDS)
                    .readTimeout(30, TimeUnit.SECONDS)
                    .followRedirects(true)
                    .followSslRedirects(true)
                    .ignoreAllSSLErrors()
                    .cache(
                        Cache(
                            directory = File(context.cacheDir, "cs_http_cache"),
                            maxSize = 50L * 1024L * 1024L,
                        ),
                    )
                    .build()
            } catch (e: Throwable) {
                Log.w(TAG, "Failed to configure app.baseClient: ${e.message}")
            }
            cloudstreamInitialized = true
        }
    }

    fun hasExtensionFile(scraperId: String): Boolean {
        val context = PluginStorage.appContext ?: return false
        return File(extensionsDir(context), "${safeFileName(scraperId)}.cs3").exists()
    }

    suspend fun downloadExtension(scraperId: String, downloadUrl: String): File? = withContext(Dispatchers.IO) {
        val context = PluginStorage.appContext ?: return@withContext null
        ensureCloudstreamInitialized()
        try {
            val dir = extensionsDir(context)
            val targetFile = File(dir, "${safeFileName(scraperId)}.cs3")

            val request = Request.Builder()
                .url(downloadUrl)
                .header("User-Agent", "MaxStream/1.0 NuvioMobile/1.0")
                .header("Cache-Control", "no-cache")
                .build()

            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    Log.e(TAG, "Failed to download extension $scraperId: HTTP ${response.code}")
                    return@withContext null
                }

                val contentLength = response.header("Content-Length")?.toLongOrNull() ?: 0
                if (contentLength > MAX_DEX_SIZE) {
                    Log.w(TAG, "Extension $scraperId too large: $contentLength bytes")
                    return@withContext null
                }

                val bytes = response.body?.bytes() ?: return@withContext null
                if (bytes.size > MAX_DEX_SIZE) {
                    Log.w(TAG, "Extension $scraperId too large: ${bytes.size} bytes")
                    return@withContext null
                }

                val partialFile = File(dir, "${safeFileName(scraperId)}.cs3.part")
                partialFile.writeBytes(bytes)

                if (targetFile.exists()) {
                    targetFile.setWritable(true)
                    targetFile.delete()
                }
                if (!partialFile.renameTo(targetFile)) {
                    partialFile.delete()
                    Log.e(TAG, "Failed to install extension $scraperId")
                    return@withContext null
                }

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    targetFile.setReadOnly()
                }

                Log.d(TAG, "Downloaded extension $scraperId: ${bytes.size} bytes")
                targetFile
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error downloading extension $scraperId: ${e.message}", e)
            null
        }
    }

    fun loadExtension(scraperId: String): List<MainAPI> {
        apiCache[scraperId]?.let { return listOf(it) }
        val context = PluginStorage.appContext ?: return emptyList()
        ensureCloudstreamInitialized()

        val dexFile = File(extensionsDir(context), "${safeFileName(scraperId)}.cs3")
        if (!dexFile.exists()) {
            Log.e(TAG, "DEX file not found for $scraperId: ${dexFile.absolutePath}")
            return emptyList()
        }

        ensureDexReadOnly(dexFile)

        return try {
            val classLoader = DexClassLoader(
                dexFile.absolutePath,
                codeCacheDir(context).absolutePath,
                null,
                context.classLoader,
            )
            classLoaderCache[scraperId] = classLoader

            val plugin = findAndLoadPlugin(classLoader, dexFile)
            if (plugin == null) {
                Log.e(TAG, "No @CloudstreamPlugin class found in $scraperId")
                return emptyList()
            }

            AcraApplication.context = context

            val activity = AcraApplication.getActivity()
            try {
                plugin.load((activity as Context?) ?: context)
            } catch (e: Exception) {
                Log.w(TAG, "plugin.load() threw: ${e.message}", e)
            } catch (e: Error) {
                Log.w(TAG, "plugin.load() linkage error: ${extractMissingClassName(e) ?: e.message}", e)
            }

            ExternalExtractorRegistry.registerAll(plugin.registeredExtractorAPIs)

            var apis = plugin.registeredMainAPIs
            if (apis.isEmpty() || plugin.registeredExtractorAPIs.isEmpty()) {
                val fallbackApis = mutableListOf<MainAPI>()
                val fallbackExtractors = mutableListOf<ExtractorApi>()
                try {
                    @Suppress("DEPRECATION")
                    val inspectDex = dalvik.system.DexFile(dexFile)
                    val allClasses = inspectDex.entries().toList()
                    inspectDex.close()

                    val candidates = allClasses.filter { className ->
                        !className.contains('$') &&
                            !className.contains("Plugin") &&
                            !className.contains("Fragment") &&
                            className.startsWith("com.")
                    }

                    for (className in candidates) {
                        try {
                            val clazz = classLoader.loadClass(className)
                            if (apis.isEmpty() &&
                                MainAPI::class.java.isAssignableFrom(clazz) &&
                                !java.lang.reflect.Modifier.isAbstract(clazz.modifiers) &&
                                !clazz.isInterface
                            ) {
                                fallbackApis.add(clazz.getDeclaredConstructor().newInstance() as MainAPI)
                            } else if (ExtractorApi::class.java.isAssignableFrom(clazz) &&
                                !java.lang.reflect.Modifier.isAbstract(clazz.modifiers)
                            ) {
                                fallbackExtractors.add(clazz.getDeclaredConstructor().newInstance() as ExtractorApi)
                            }
                        } catch (_: Throwable) {
                        }
                    }
                } catch (_: Exception) {
                }

                if (fallbackApis.isNotEmpty()) apis = fallbackApis
                if (fallbackExtractors.isNotEmpty()) ExternalExtractorRegistry.registerAll(fallbackExtractors)
            }

            apis.forEach { api -> apiCache["$scraperId:${api.name}"] = api }
            if (apis.isNotEmpty()) apiCache[scraperId] = apis.first()

            Log.d(TAG, "Loaded extension $scraperId: ${apis.size} providers")
            apis
        } catch (e: Exception) {
            Log.e(TAG, "Failed to load extension $scraperId: ${e.message}", e)
            emptyList()
        } catch (e: Error) {
            Log.e(TAG, "Failed to load extension $scraperId: ${extractMissingClassName(e) ?: e.message}", e)
            emptyList()
        }
    }

    fun getApi(scraperId: String): MainAPI? =
        apiCache[scraperId] ?: loadExtension(scraperId).firstOrNull()

    fun ensureExtractorsLoaded(scraperIds: List<String>) {
        val context = PluginStorage.appContext ?: return
        ensureCloudstreamInitialized()
        val idsToLoad = scraperIds.filter { it !in extractorPreloadedIds }
        if (idsToLoad.isEmpty()) return

        AcraApplication.context = context

        for (scraperId in idsToLoad) {
            extractorPreloadedIds.add(scraperId)
            val dexFile = File(extensionsDir(context), "${safeFileName(scraperId)}.cs3")
            if (!dexFile.exists()) continue
            ensureDexReadOnly(dexFile)

            try {
                val classLoader = classLoaderCache.getOrPut(scraperId) {
                    DexClassLoader(
                        dexFile.absolutePath,
                        codeCacheDir(context).absolutePath,
                        null,
                        context.classLoader,
                    )
                }
                val plugin = findAndLoadPlugin(classLoader, dexFile)
                if (plugin != null) {
                    val activity = AcraApplication.getActivity()
                    try {
                        plugin.load((activity as Context?) ?: context)
                    } catch (_: Throwable) {
                    }
                    if (plugin.registeredExtractorAPIs.isNotEmpty()) {
                        ExternalExtractorRegistry.registerAll(plugin.registeredExtractorAPIs)
                        continue
                    }
                }

                @Suppress("DEPRECATION")
                val inspectDex = dalvik.system.DexFile(dexFile)
                val allClasses = inspectDex.entries().toList()
                inspectDex.close()

                for (className in allClasses) {
                    if (className.contains('$')) continue
                    try {
                        val clazz = classLoader.loadClass(className)
                        if (ExtractorApi::class.java.isAssignableFrom(clazz) &&
                            !java.lang.reflect.Modifier.isAbstract(clazz.modifiers)
                        ) {
                            ExternalExtractorRegistry.registerExtractor(
                                clazz.getDeclaredConstructor().newInstance() as ExtractorApi
                            )
                        }
                    } catch (_: Throwable) {
                    }
                }
            } catch (e: Throwable) {
                Log.w(TAG, "ensureExtractorsLoaded failed for $scraperId: ${e.message}")
            }
        }
    }

    fun clearAll() {
        apiCache.clear()
        classLoaderCache.clear()
        extractorPreloadedIds.clear()
        val context = PluginStorage.appContext ?: return
        extensionsDir(context).listFiles()?.forEach { file ->
            runCatching {
                file.setWritable(true)
                file.delete()
            }
        }
    }

    fun deleteExtension(scraperId: String) {
        apiCache.keys.filter { it.startsWith(scraperId) }.forEach { apiCache.remove(it) }
        classLoaderCache.remove(scraperId)
        extractorPreloadedIds.remove(scraperId)
        val context = PluginStorage.appContext ?: return
        val file = File(extensionsDir(context), "${safeFileName(scraperId)}.cs3")
        if (file.exists()) {
            file.setWritable(true)
            file.delete()
        }
    }

    private fun ensureDexReadOnly(dexFile: File) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && dexFile.canWrite()) {
            dexFile.setReadOnly()
        }
    }

    private fun extractMissingClassName(e: Error): String? {
        val msg = e.message ?: return null
        val match = Regex("""(?:L?)([\w/.]+)(?:;)?""").find(msg)
        return match?.groupValues?.get(1)?.replace('/', '.')
    }

    private fun findAndLoadPlugin(classLoader: DexClassLoader, cs3File: File): Plugin? {
        val pluginClassName = readPluginClassNameFromZip(cs3File)
        if (pluginClassName != null) {
            try {
                val clazz = classLoader.loadClass(pluginClassName)
                val instance = clazz.getDeclaredConstructor().newInstance()
                if (instance is Plugin) return instance
                if (looksLikePlugin(instance)) return ReflectivePluginWrapper(instance)
            } catch (e: Throwable) {
                Log.e(TAG, "Failed to load manifest class $pluginClassName: ${e.message}", e)
            }
        }
        return scanForPluginClass(classLoader, cs3File)
    }

    private fun readPluginClassNameFromZip(cs3File: File): String? {
        return try {
            ZipFile(cs3File).use { zip ->
                val manifestEntry = zip.getEntry("manifest.json") ?: return null
                val json = zip.getInputStream(manifestEntry).bufferedReader().readText()
                JSONObject(json).optString("pluginClassName", null)
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun scanForPluginClass(classLoader: DexClassLoader, cs3File: File): Plugin? {
        try {
            @Suppress("DEPRECATION")
            val dex = dalvik.system.DexFile(cs3File)
            val entries = dex.entries()
            while (entries.hasMoreElements()) {
                val className = entries.nextElement()
                try {
                    val clazz = classLoader.loadClass(className)
                    if (clazz.isAnnotationPresent(CloudstreamPlugin::class.java)) {
                        val instance = clazz.getDeclaredConstructor().newInstance()
                        if (instance is Plugin) {
                            dex.close()
                            return instance
                        }
                        if (looksLikePlugin(instance)) {
                            dex.close()
                            return ReflectivePluginWrapper(instance)
                        }
                    }
                } catch (_: Throwable) {
                }
            }
            dex.close()
        } catch (e: Exception) {
            Log.e(TAG, "Error scanning DEX: ${e.message}", e)
        }
        return null
    }
}
