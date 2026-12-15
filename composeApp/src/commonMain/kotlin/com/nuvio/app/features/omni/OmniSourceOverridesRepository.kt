package com.nuvio.app.features.omni

import com.nuvio.app.core.network.SupabaseProvider
import io.github.jan.supabase.postgrest.postgrest
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class OmniSourceOverride(
    @SerialName("source_key") val sourceKey: String,
    @SerialName("display_alias") val displayAlias: String? = null,
    @SerialName("tags") val tags: String? = null,
    @SerialName("enabled") val enabled: Boolean = true,
)

internal data class ResolvedOmniProvider(
    val provider: OmniProviderInfo,
    val displayLabel: String,
    val tags: String?,
)

object OmniSourceOverridesRepository {
    private val _overrides = MutableStateFlow<List<OmniSourceOverride>>(emptyList())
    val overrides: StateFlow<List<OmniSourceOverride>> = _overrides.asStateFlow()

    suspend fun refresh(): List<OmniSourceOverride> {
        val fetched = runCatching {
            SupabaseProvider.client.postgrest
                .from("omni_source_overrides")
                .select()
                .decodeList<OmniSourceOverride>()
        }.getOrNull()
        if (fetched != null) {
            _overrides.value = fetched
        }
        return _overrides.value
    }

    internal fun resolveProviders(
        providers: List<OmniProviderInfo>,
        overridesList: List<OmniSourceOverride> = _overrides.value,
    ): List<ResolvedOmniProvider> {
        if (providers.isEmpty()) return emptyList()
        val byKey = overridesList.associateBy { it.sourceKey.trim().lowercase() }
        val enabledPairs = providers.mapIndexedNotNull { rawIdx, provider ->
            val slotKey = "slot:${rawIdx + 1}"
            val ov = byKey[provider.scraperId.trim().lowercase()]
                ?: byKey[provider.name.trim().lowercase()]
                ?: byKey[slotKey]
            if (ov?.enabled == false) {
                null
            } else {
                provider to ov
            }
        }
        return enabledPairs.mapIndexed { visibleIdx, (provider, ov) ->
            ResolvedOmniProvider(
                provider = provider,
                displayLabel = ov?.displayAlias?.trim()?.takeIf { it.isNotEmpty() }
                    ?: "Server ${visibleIdx + 1}",
                tags = ov?.tags?.trim()?.takeIf { it.isNotEmpty() },
            )
        }
    }
}
