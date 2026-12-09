package com.nuvio.app.core.billing

import co.touchlab.kermit.Logger
import com.nuvio.app.core.auth.AuthRepository
import com.nuvio.app.core.auth.AuthState
import com.nuvio.app.core.network.SupabaseProvider
import io.github.jan.supabase.postgrest.postgrest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class UserEntitlement(
    @SerialName("plan_code") val planCode: String = "free",
    @SerialName("status") val status: String = "inactive",
    @SerialName("max_profiles") val maxProfiles: Int = 1,
    @SerialName("allow_custom_addons") val allowCustomAddons: Boolean = false,
    @SerialName("allow_custom_plugins") val allowCustomPlugins: Boolean = false,
    @SerialName("current_period_end") val currentPeriodEnd: String? = null,
    @SerialName("is_active") val isActive: Boolean = false,
) {
    val isAdmin: Boolean
        get() = isActive && planCode.equals("admin", ignoreCase = true)

    val displayPlanName: String
        get() = when (planCode.lowercase()) {
            "base_29" -> "Base Plan (₹29/mo)"
            "plus_39" -> "Plus Plan (₹39/mo)"
            "family_59" -> "Family Plan (₹59/mo)"
            "admin" -> "Admin"
            else -> if (isActive) planCode else "Free"
        }
}

object EntitlementRepository {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val log = Logger.withTag("EntitlementRepository")

    private val _entitlement = MutableStateFlow(UserEntitlement())
    val entitlement: StateFlow<UserEntitlement> = _entitlement.asStateFlow()

    fun refreshAsync() {
        scope.launch {
            refresh()
        }
    }

    suspend fun refresh() {
        val authState = AuthRepository.state.value
        if (authState !is AuthState.Authenticated || authState.isAnonymous) {
            _entitlement.value = UserEntitlement()
            return
        }

        runCatching {
            val rows = SupabaseProvider.client.postgrest
                .rpc("get_my_entitlement")
                .decodeList<UserEntitlement>()
            _entitlement.value = rows.firstOrNull() ?: UserEntitlement()
        }.onFailure { error ->
            log.w(error) { "Failed to refresh entitlement; keeping current state" }
        }
    }

    fun clear() {
        _entitlement.value = UserEntitlement()
    }
}
