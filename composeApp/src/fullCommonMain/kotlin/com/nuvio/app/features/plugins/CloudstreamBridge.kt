package com.nuvio.app.features.plugins

internal const val CLOUDSTREAM_CODE_PREFIX = "__CLOUDSTREAM__:"

internal fun PluginScraper.isCloudstreamExtension(): Boolean =
    filename.endsWith(".cs3", ignoreCase = true) ||
        code.startsWith(CLOUDSTREAM_CODE_PREFIX)
