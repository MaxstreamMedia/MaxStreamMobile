package com.nuvio.app.features.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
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
import androidx.compose.ui.draw.clip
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
    val tagline: String,
    val features: List<String>,
)

private val MAXSTREAM_PLANS = listOf(
    PlanTierUi(
        code = "free",
        title = "Free",
        price = "₹0 / mo",
        tagline = "1 profile · Basic access",
        features = listOf(
            "1 local & cloud profile",
            "Managed catalog & stream playback",
            "Standard device support",
        ),
    ),
    PlanTierUi(
        code = "base_29",
        title = "Base Managed",
        price = "₹29 / mo",
        tagline = "1 cloud profile · Managed sync",
        features = listOf(
            "1 managed cloud profile",
            "Curated sources synced across Mobile, TV & Desktop",
            "Watch history & library cloud backup",
        ),
    ),
    PlanTierUi(
        code = "plus_39",
        title = "Plus (+BYOC)",
        price = "₹39 / mo",
        tagline = "2 cloud profiles · Custom sources",
        features = listOf(
            "Up to 2 synced cloud profiles",
            "Curated + custom BYOC source support",
            "Cross-device sync across Mobile, TV, Desktop & Smart TV",
        ),
    ),
    PlanTierUi(
        code = "family_59",
        title = "Family (4 Profiles)",
        price = "₹59 / mo",
        tagline = "4 cloud profiles · Full family sync",
        features = listOf(
            "Up to 4 synced cloud profiles with PIN lock",
            "Full curated + custom BYOC source support",
            "Priority cloud sync across all devices",
        ),
    ),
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
    var expandedCode by remember { mutableStateOf<String?>(entitlement.planCode) }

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
                        style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = if (entitlement.isActive) {
                            "Active MaxStream cloud profile subscription"
                        } else {
                            "Free tier active · Tap a plan below to view details"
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
                label = "Sync Mode",
                value = if (entitlement.allowCustomAddons || entitlement.isAdmin) "Custom + Managed" else "Managed Cloud",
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

        NuvioSectionLabel("AVAILABLE PLANS (TAP TO EXPAND)")
        MAXSTREAM_PLANS.forEach { tier ->
            val isCurrent = entitlement.planCode.equals(tier.code, ignoreCase = true) ||
                (!entitlement.isActive && tier.code == "free")
            val isExpanded = expandedCode == tier.code

            NuvioSurfaceCard {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .clickable {
                            expandedCode = if (isExpanded) null else tier.code
                        },
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(
                                    text = tier.title,
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                if (isCurrent) {
                                    NuvioInfoBadge(text = "Current")
                                }
                            }
                            Spacer(modifier = Modifier.height(2.dp))
                            Text(
                                text = tier.tagline,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            NuvioInfoBadge(text = tier.price)
                            Icon(
                                imageVector = if (isExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                contentDescription = if (isExpanded) "Collapse" else "Expand",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    AnimatedVisibility(visible = isExpanded) {
                        Column(modifier = Modifier.fillMaxWidth().padding(top = 12.dp)) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                            Spacer(modifier = Modifier.height(12.dp))
                            tier.features.forEach { feature ->
                                Row(
                                    modifier = Modifier.padding(vertical = 3.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.CheckCircle,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = feature,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(10.dp))
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(
                                        MaterialTheme.colorScheme.surfaceVariant,
                                        RoundedCornerShape(10.dp),
                                    )
                                    .padding(horizontal = 12.dp, vertical = 8.dp),
                            ) {
                                Text(
                                    text = if (isCurrent) {
                                        "This plan is currently active on your account."
                                    } else {
                                        "To upgrade or switch to ${tier.title}, complete checkout with your account email or contact MaxStream support."
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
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
