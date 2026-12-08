package com.nuvio.app.features.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.billing.EntitlementRepository
import com.nuvio.app.core.ui.NuvioInfoBadge
import com.nuvio.app.core.ui.NuvioPrimaryButton
import com.nuvio.app.core.ui.NuvioSectionLabel
import com.nuvio.app.core.ui.NuvioSurfaceCard
import kotlinx.coroutines.launch

private data class PlanTierUi(
    val code: String,
    val title: String,
    val price: String,
    val summary: String,
)

private val MAXSTREAM_PLANS = listOf(
    PlanTierUi("free", "Free", "₹0 / mo", "1 profile · Managed add-ons only"),
    PlanTierUi("base_29", "Base Managed", "₹29 / mo", "1 cloud profile · Curated add-ons synced across all devices"),
    PlanTierUi("plus_39", "Plus (+BYOC)", "₹39 / mo", "2 cloud profiles · Custom add-on & extension URLs enabled"),
    PlanTierUi("family_59", "Family (4 Profiles)", "₹59 / mo", "4 cloud profiles · Full cross-device sync + BYOC enabled"),
)

internal fun LazyListScope.planSettingsContent(
    isTablet: Boolean,
) {
    item(key = "plan-overview") {
        PlanSettingsSection(isTablet = isTablet)
    }
}

@Composable
private fun PlanSettingsSection(isTablet: Boolean) {
    val entitlement by EntitlementRepository.entitlement.collectAsStateWithLifecycle()
    val coroutineScope = rememberCoroutineScope()
    var refreshing by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        EntitlementRepository.refreshAsync()
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(if (isTablet) 14.dp else 12.dp),
    ) {
        NuvioSectionLabel("CURRENT PLAN")
        NuvioSurfaceCard {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = entitlement.displayPlanName,
                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = if (entitlement.isActive) {
                            "Your MaxStream cloud profile plan is active."
                        } else {
                            "Free tier active. Upgrade to unlock extra profiles and cloud features."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                NuvioInfoBadge(text = if (entitlement.isActive) "Active" else "Free")
            }

            Spacer(modifier = Modifier.height(14.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Spacer(modifier = Modifier.height(14.dp))

            PlanStatRow(label = "Profile Limit", value = "${entitlement.maxProfiles} profile(s)")
            Spacer(modifier = Modifier.height(8.dp))
            PlanStatRow(
                label = "Add-ons",
                value = if (entitlement.allowCustomAddons) "Custom + Managed" else "Managed by MaxStream",
            )
            Spacer(modifier = Modifier.height(8.dp))
            PlanStatRow(
                label = "Extensions",
                value = if (entitlement.allowCustomPlugins) "Custom + Managed" else "Managed by MaxStream",
            )
            entitlement.currentPeriodEnd?.takeIf { it.isNotBlank() }?.let { end ->
                Spacer(modifier = Modifier.height(8.dp))
                PlanStatRow(label = "Renews / Expires", value = end.substringBefore('T'))
            }

            Spacer(modifier = Modifier.height(16.dp))
            NuvioPrimaryButton(
                text = if (refreshing) "Refreshing..." else "Refresh Plan Status",
                enabled = !refreshing,
                onClick = {
                    refreshing = true
                    coroutineScope.launch {
                        EntitlementRepository.refresh()
                        refreshing = false
                    }
                },
            )
        }

        NuvioSectionLabel("AVAILABLE PLANS")
        NuvioSurfaceCard {
            MAXSTREAM_PLANS.forEachIndexed { index, tier ->
                if (index > 0) {
                    Spacer(modifier = Modifier.height(12.dp))
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    Spacer(modifier = Modifier.height(12.dp))
                }
                val isCurrent = entitlement.planCode.equals(tier.code, ignoreCase = true) ||
                    (!entitlement.isActive && tier.code == "free")
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = tier.title,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = tier.summary,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    NuvioInfoBadge(
                        text = if (isCurrent) "${tier.price} · Current" else tier.price,
                    )
                }
            }
        }
    }
}

@Composable
private fun PlanStatRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}
