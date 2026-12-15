package com.nuvio.app.features.omni

internal data class OmniProgressMeta(
    val scraperId: String,
    val itemUrl: String,
    val title: String,
    val posterUrl: String?,
)

private const val OMNI_PROGRESS_PREFIX = "omni|"

private fun encodeOmniPart(value: String): String =
    value.replace("%", "%25").replace("|", "%7C")

private fun decodeOmniPart(value: String): String =
    value.replace("%7C", "|").replace("%25", "%")

internal fun encodeOmniProgressId(
    scraperId: String,
    itemUrl: String,
    title: String,
    posterUrl: String?,
): String = listOf(
    "omni",
    encodeOmniPart(scraperId),
    encodeOmniPart(itemUrl),
    encodeOmniPart(title),
    encodeOmniPart(posterUrl.orEmpty()),
).joinToString("|")

internal fun decodeOmniProgressId(contentId: String): OmniProgressMeta? {
    if (!contentId.startsWith(OMNI_PROGRESS_PREFIX)) return null
    val parts = contentId.split("|")
    if (parts.size < 5) return null
    return OmniProgressMeta(
        scraperId = decodeOmniPart(parts[1]),
        itemUrl = decodeOmniPart(parts[2]),
        title = decodeOmniPart(parts[3]),
        posterUrl = decodeOmniPart(parts[4]).takeIf { it.isNotBlank() },
    )
}
