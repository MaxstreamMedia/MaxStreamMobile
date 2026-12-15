package com.nuvio.app.features.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.billing.EntitlementRepository
import com.nuvio.app.core.ui.NuvioInfoBadge
import com.nuvio.app.core.ui.NuvioPrimaryButton
import com.nuvio.app.core.ui.NuvioSectionLabel
import com.nuvio.app.core.ui.NuvioSurfaceCard
import com.nuvio.app.core.ui.NuvioToastController
import com.nuvio.app.core.ui.encodeQrMatrix
import kotlinx.coroutines.launch

private data class PlanTierUi(
    val code: String,
    val title: String,
    val price: String,
    val amountInr: Int,
    val tagline: String,
    val features: List<String>,
)

private val MAXSTREAM_PLANS = listOf(
    PlanTierUi(
        code = "free",
        title = "Free",
        price = "₹0 / mo",
        amountInr = 0,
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
        amountInr = 29,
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
        amountInr = 39,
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
        amountInr = 59,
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
                            if (tier.amountInr > 0 && !isCurrent) {
                                UpiPaymentQrCard(
                                    planCode = tier.code,
                                    planTitle = tier.title,
                                    amountInr = tier.amountInr,
                                )
                            } else {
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
                                            "To upgrade or switch to ${tier.title}, select a paid tier below."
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
}

@Composable
private fun UpiPaymentQrCard(
    planCode: String,
    planTitle: String,
    amountInr: Int,
) {
    val uriHandler = LocalUriHandler.current
    val clipboard = LocalClipboardManager.current
    val upiUri = remember(planCode, amountInr) {
        "upi://pay?pa=8239983037@mbk&pn=Abhishek%20Sharma&am=$amountInr&cu=INR&tn=MaxStream%20$planCode"
    }
    val matrix = remember(upiUri) { encodeQrMatrix(upiUri) }
    val accentColor = MaterialTheme.colorScheme.primary

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
            .border(1.dp, accentColor.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
            .padding(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = "Pay ₹$amountInr / mo · $planTitle",
            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onSurface,
        )

        if (matrix.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .size(168.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color.White)
                    .padding(12.dp),
                contentAlignment = Alignment.Center,
            ) {
                Canvas(modifier = Modifier.fillMaxWidth().height(144.dp)) {
                    val count = matrix.size
                    val cell = size.width / count
                    val dotRadius = cell * 0.42f
                    val finderSize = 7
                    fun isFinder(r: Int, c: Int): Boolean =
                        (r < finderSize && c < finderSize) ||
                            (r < finderSize && c >= count - finderSize) ||
                            (r >= count - finderSize && c < finderSize)

                    val centerStart = (count / 2) - 3
                    val centerEnd = (count / 2) + 3
                    fun isCenterBadge(r: Int, c: Int): Boolean =
                        r in centerStart..centerEnd && c in centerStart..centerEnd

                    val darkColor = Color(0xFF101018)
                    for (r in 0 until count) {
                        for (c in 0 until count) {
                            if (!matrix[r][c] || isFinder(r, c) || isCenterBadge(r, c)) continue
                            drawCircle(
                                color = darkColor,
                                radius = dotRadius,
                                center = Offset(c * cell + cell / 2f, r * cell + cell / 2f),
                            )
                        }
                    }

                    val finderOrigins = listOf(
                        0 to 0,
                        0 to (count - finderSize),
                        (count - finderSize) to 0,
                    )
                    for ((fr, fc) in finderOrigins) {
                        val topLeft = Offset(fc * cell, fr * cell)
                        val boxSize = finderSize * cell
                        drawRoundRect(
                            color = accentColor,
                            topLeft = Offset(topLeft.x + cell * 0.5f, topLeft.y + cell * 0.5f),
                            size = Size(boxSize - cell, boxSize - cell),
                            cornerRadius = CornerRadius(cell * 1.4f, cell * 1.4f),
                            style = Stroke(width = cell * 0.95f),
                        )
                        drawRoundRect(
                            color = darkColor,
                            topLeft = Offset(topLeft.x + cell * 2f, topLeft.y + cell * 2f),
                            size = Size(cell * 3f, cell * 3f),
                            cornerRadius = CornerRadius(cell * 0.9f, cell * 0.9f),
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(accentColor),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = "M",
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.ExtraBold),
                        color = Color.White,
                    )
                }
            }
        }

        Text(
            text = "Abhishek Sharma · 8239983037@mbk",
            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onSurface,
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(accentColor)
                    .clickable {
                        runCatching { uriHandler.openUri("https://w6em.app.link/o8xHSEtfT8b") }
                    }
                    .padding(vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "Pay via UPI App",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = Color.White,
                )
            }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surface)
                    .clickable {
                        clipboard.setText(AnnotatedString("8239983037@mbk"))
                        NuvioToastController.show("Copied UPI ID: 8239983037@mbk")
                    }
                    .padding(vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "Copy UPI ID",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onSurface,
                )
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
