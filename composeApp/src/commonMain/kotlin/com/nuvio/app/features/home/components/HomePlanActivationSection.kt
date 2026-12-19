package com.nuvio.app.features.home.components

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nuvio.app.core.billing.EntitlementRepository
import com.nuvio.app.core.ui.NuvioInfoBadge
import com.nuvio.app.core.ui.NuvioPrimaryButton
import com.nuvio.app.core.ui.NuvioSurfaceCard
import com.nuvio.app.core.ui.encodeQrMatrix

private data class HomePlanOption(
    val code: String,
    val title: String,
    val price: String,
    val amountInr: Int,
    val summary: String,
)

private val HOME_PLAN_OPTIONS = listOf(
    HomePlanOption("base_29", "Base Managed", "₹29 / mo", 29, "1 cloud profile · Curated catalogs & Omni servers"),
    HomePlanOption("plus_39", "Plus (+BYOC)", "₹39 / mo", 39, "2 cloud profiles · Custom sources & full sync"),
    HomePlanOption("family_59", "Family", "₹59 / mo", 59, "4 cloud profiles · Multi-device streaming"),
)

@Composable
fun HomePlanActivationSection(
    onRefreshSync: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val entitlement by EntitlementRepository.entitlement.collectAsStateWithLifecycle()
    val uriHandler = LocalUriHandler.current
    var selectedPlan by remember { mutableStateOf<HomePlanOption?>(null) }

    val isExpired = entitlement.status.equals("expired", ignoreCase = true) ||
        entitlement.status.equals("canceled", ignoreCase = true)

    Column(
        modifier = modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        NuvioSurfaceCard(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                NuvioInfoBadge(
                    text = if (isExpired) "Plan Expired" else "Activation Required",
                )
                Text(
                    text = if (isExpired) {
                        "Your MaxStream plan has expired"
                    } else {
                        "Activate a MaxStream plan"
                    },
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = if (isExpired) {
                        "Renew or activate a plan below to restore your catalogs, Omni servers, and cloud sync."
                    } else {
                        "No active catalogs are synced yet. Choose a plan below or tap Refresh Sync if your provider just updated your account."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(4.dp))
                OutlinedButton(
                    onClick = onRefreshSync,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Refresh Sync")
                }
            }
        }

        HOME_PLAN_OPTIONS.forEach { plan ->
            val isCurrent = entitlement.planCode.equals(plan.code, ignoreCase = true) && !isExpired
            NuvioSurfaceCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { selectedPlan = plan },
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = plan.title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = plan.summary,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            text = plan.price,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = if (isCurrent) "Current" else "Activate",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }

    selectedPlan?.let { plan ->
        val upiUri = "upi://pay?pa=8239983037@mbk&pn=Abhishek%20Sharma&am=${plan.amountInr}&cu=INR&tn=MaxStream%20${plan.code}"
        val matrix = remember(upiUri) { encodeQrMatrix(upiUri) }
        AlertDialog(
            onDismissRequest = { selectedPlan = null },
            title = { Text("Activate ${plan.title} (${plan.price})") },
            text = {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    if (matrix != null) {
                        Box(
                            modifier = Modifier
                                .size(190.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color.White)
                                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp))
                                .padding(12.dp),
                        ) {
                            Canvas(modifier = Modifier.matchParentSize()) {
                                val cell = size.width / matrix.size.toFloat()
                                for (y in matrix.indices) {
                                    for (x in matrix.indices) {
                                        if (matrix[y][x]) {
                                            drawRect(
                                                color = Color.Black,
                                                topLeft = Offset(x * cell, y * cell),
                                                size = Size(cell + 0.5f, cell + 0.5f),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                    Text(
                        text = "Scan with any UPI app or pay to 8239983037@mbk",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    NuvioPrimaryButton(
                        text = "Pay ${plan.price} via UPI",
                        onClick = { runCatching { uriHandler.openUri("https://w6em.app.link/o8xHSEtfT8b") } },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    selectedPlan = null
                    onRefreshSync()
                }) {
                    Text("I've Paid · Refresh")
                }
            },
            dismissButton = {
                TextButton(onClick = { selectedPlan = null }) {
                    Text("Close")
                }
            },
        )
    }
}
