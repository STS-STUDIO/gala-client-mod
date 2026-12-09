@file:OptIn(ExperimentalOneConfigUiApi::class)

package org.polyfrost.polyplus.client.gui.wardrobe

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.polyfrost.oneconfig.api.ui.v1.ExperimentalOneConfigUiApi
import org.polyfrost.oneconfig.api.ui.v1.components.ControlSize
import org.polyfrost.oneconfig.api.ui.v1.components.ControlStyle
import org.polyfrost.oneconfig.api.ui.v1.components.DialogTitle
import org.polyfrost.oneconfig.api.ui.v1.components.IconButton
import org.polyfrost.oneconfig.api.ui.v1.components.ModalDialog
import org.polyfrost.oneconfig.api.ui.v1.components.Text
import org.polyfrost.oneconfig.api.ui.v1.components.TextButton
import org.polyfrost.oneconfig.api.ui.v1.components.oneConfigClickable
import org.polyfrost.oneconfig.api.ui.v1.theme.OneConfigTheme
import org.polyfrost.polyplus.client.cosmetics.NexGemsService
import org.polyfrost.polyplus.client.cosmetics.NexGemsTier
import org.polyfrost.polyplus.client.gui.RasterImage
import org.polyfrost.polyplus.client.gui.SocialTextSecondary
import org.polyfrost.polyplus.client.gui.lobbyshell.LobbyIcons

@Composable
internal fun NexGemsPill(
    onClick: () -> Unit = { NexGemsService.openModal() },
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .height(34.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(Color(0xFF202228))
            .oneConfigClickable("Purchase Gems", onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        RasterImage("assets/polyplus/mainmenu/nexgems.png", Modifier.size(20.dp))
        Text(
            "${NexGemsService.balance}",
            color = Color(0xFFFBBF24),
            style = OneConfigTheme.current.typography.body.copy(fontWeight = FontWeight.Bold, fontSize = 13.sp),
        )
        Box(
            modifier = Modifier
                .size(16.dp)
                .clip(CircleShape)
                .background(Color(0xFF22C55E)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                "+",
                color = Color.White,
                style = OneConfigTheme.current.typography.small.copy(fontWeight = FontWeight.Bold, fontSize = 11.sp),
            )
        }
    }
}

@Composable
internal fun NexGemsModal(onClaimed: (Int) -> Unit = {}) {
    if (!NexGemsService.modalOpen) return

    ModalDialog(
        onDismiss = NexGemsService::closeModal,
        width = 620.dp,
        dismissOnScrim = true,
        scrollBody = false,
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                DialogTitle("Purchase Gems")
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xFF202228))
                            .border(1.dp, Color(0xFF2F333F), RoundedCornerShape(8.dp))
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        RasterImage("assets/polyplus/mainmenu/nexgems.png", Modifier.size(16.dp))
                        Text(
                            "${NexGemsService.balance}",
                            color = Color.White,
                            style = OneConfigTheme.current.typography.body.copy(fontWeight = FontWeight.Bold, fontSize = 13.sp),
                        )
                    }
                    IconButton(
                        icon = LobbyIcons.CLOSE,
                        contentDescription = "Close",
                        onClick = NexGemsService::closeModal,
                    )
                }
            }

            if (NexGemsService.isWaitingPayment) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0x3310B981))
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    RasterImage("assets/polyplus/mainmenu/nexgems.png", Modifier.size(20.dp))
                    Text(
                        NexGemsService.statusMessage.ifBlank { "PayNow checkout opened in your browser." },
                        color = Color(0xFF34D399),
                        style = OneConfigTheme.current.typography.body.copy(fontWeight = FontWeight.SemiBold, fontSize = 13.sp),
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        text = "Refresh",
                        onClick = { NexGemsService.refreshBalanceNow() },
                        style = ControlStyle.Secondary,
                        size = ControlSize.Regular,
                    )
                }
            }

            val balance = NexGemsService.balance
            val req = NexGemsService.modalRequiredGems
            val item = NexGemsService.modalItemName.ifBlank { "Cart items" }
            if (req > 0 && req > balance) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0x33F59E0B))
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "Need $req for $item (${req - balance} more needed)",
                        color = Color(0xFFF59E0B),
                        style = OneConfigTheme.current.typography.body.copy(fontWeight = FontWeight.Bold, fontSize = 13.sp),
                    )
                }
            }

            val topTiers = NexGemsService.TIERS.take(3)
            val bottomTiers = NexGemsService.TIERS.drop(3)

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                topTiers.forEach { tier ->
                    NexGemsOfferCard(
                        tier = tier,
                        modifier = Modifier.weight(1f),
                        onBuy = { NexGemsService.startCheckout(tier) },
                    )
                }
            }

            if (bottomTiers.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    bottomTiers.forEach { tier ->
                        NexGemsOfferCard(
                            tier = tier,
                            modifier = Modifier.weight(1f),
                            onBuy = { NexGemsService.startCheckout(tier) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun NexGemsOfferCard(
    tier: NexGemsTier,
    modifier: Modifier = Modifier,
    onBuy: () -> Unit,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0xFF22252D))
            .border(1.dp, Color(0xFF2F333F), RoundedCornerShape(12.dp))
            .oneConfigClickable(tier.priceLabel, onBuy)
            .padding(horizontal = 12.dp, vertical = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(modifier = Modifier.fillMaxWidth().height(16.dp), contentAlignment = Alignment.CenterEnd) {
            if (tier.bonus != null) {
                Text(
                    tier.bonus,
                    color = Color.White,
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .background(Color(0xFF22C55E))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                    style = OneConfigTheme.current.typography.small.copy(fontWeight = FontWeight.Bold, fontSize = 9.sp),
                )
            }
        }

        RasterImage("assets/polyplus/mainmenu/nexgems.png", Modifier.size(42.dp))

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Text(
                "${tier.gems}",
                color = Color(0xFFFBBF24),
                style = OneConfigTheme.current.typography.body.copy(fontWeight = FontWeight.Bold, fontSize = 18.sp),
            )
        }

        Text(
            tier.name,
            color = SocialTextSecondary,
            style = OneConfigTheme.current.typography.small.copy(fontSize = 11.sp),
            textAlign = TextAlign.Center,
            maxLines = 1,
        )

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(8.dp))
                .background(Color(0xFF16A34A))
                .oneConfigClickable(tier.priceLabel, onBuy)
                .padding(vertical = 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                "$${String.format(java.util.Locale.US, "%.2f", tier.priceUsd)} USD",
                color = Color.White,
                style = OneConfigTheme.current.typography.body.copy(fontWeight = FontWeight.Bold, fontSize = 12.sp),
            )
        }
    }
}
