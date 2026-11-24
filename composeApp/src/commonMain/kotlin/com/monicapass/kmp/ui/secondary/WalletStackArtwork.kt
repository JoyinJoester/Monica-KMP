package com.monicapass.kmp.ui.secondary

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import com.monicapass.kmp.domain.*
import com.monicapass.kmp.presentation.VaultAppState
import com.monicapass.kmp.ui.icons.MonicaIcons

@Composable
internal fun WalletStackBackplates(layerCount: Int, modifier: Modifier = Modifier) {
    val color = MaterialTheme.colorScheme.surfaceContainerHighest
    val edge = MaterialTheme.colorScheme.outlineVariant
    Box(modifier) {
        for (layer in layerCount.coerceIn(0, 3) downTo 1) {
            Box(Modifier.fillMaxSize().graphicsLayer {
                scaleX = 1f - layer * .035f
                translationY = (layer * 4).dp.toPx()
                transformOrigin = TransformOrigin(.5f, 1f)
            }.clip(RoundedCornerShape(percent = 6)).background(androidx.compose.ui.graphics.lerp(color, edge, layer * .14f)))
        }
    }
}

@Composable
internal fun WalletStackFace(item: VaultSecureItem, state: VaultAppState, modifier: Modifier = Modifier, elevation: Dp = 2.dp,
    readAttachment: suspend (String) -> ByteArray? = { state.loadSecureItemDraftAttachmentBytes(item.id, it) }) {
    val config = item.walletCardFace()
    val bitmap = rememberWalletFaceBitmap(item.id, config, item.attachments, state, readAttachment)
    val shape = RoundedCornerShape(percent = 6)
    val foreground = if (bitmap != null) Color.White else MaterialTheme.colorScheme.onSurface
    val mode = config?.displayMode ?: VaultCardFaceDisplayMode.ALL
    val bank = item.bankCard
    val document = item.document
    val address = item.billingAddress
    val brand = bank?.let { CardBrandDetector.detectStoredCard(it.cardNumber, listOf(it.brand, item.title, it.nickname, it.bankName).joinToString(" ")) }
    val showBrand = brand != null && config?.showBrandIcon != false && mode != VaultCardFaceDisplayMode.HIDDEN
    val identifier = bank?.cardNumber ?: document?.documentNumber
        ?: listOfNotNull(address?.streetAddress, address?.apartment).filter(String::isNotBlank).joinToString(" ")
    val footerStart = bank?.cardholderName ?: document?.fullName
        ?: listOfNotNull(address?.city, address?.stateProvince).filter(String::isNotBlank).joinToString(" ")
    val footerEnd = bank?.let { listOf(it.expiryMonth, it.expiryYear).filter(String::isNotBlank).joinToString("/") }
        ?: document?.let { it.walletFields["serviceNumber"].orEmpty().ifBlank { it.expiryDate } }
        ?: listOfNotNull(address?.postalCode, address?.country).filter(String::isNotBlank).joinToString(" ")
    BoxWithConstraints(modifier.shadow(elevation, shape).clip(shape).background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
        val compact = maxWidth < 300.dp
        val inset = if (compact) 14.dp else 20.dp
        if (bitmap != null && config != null) WalletFaceImage(bitmap, config, Modifier.fillMaxSize())
        if (bitmap != null && mode != VaultCardFaceDisplayMode.HIDDEN) {
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color.Black.copy(alpha = .4f), .35f to Color.Transparent, 1f to Color.Black.copy(alpha = .56f))))
        }
        if (mode == VaultCardFaceDisplayMode.ALL) {
            Row(Modifier.align(Alignment.TopStart).fillMaxWidth().padding(inset), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                if (brand == null) Icon(if (document != null) MonicaIcons.Field.identityDocument else MonicaIcons.Field.source, null, Modifier.size(24.dp), tint = foreground)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(item.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, color = foreground, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val subtitle = bank?.bankName ?: document?.issuedBy ?: address?.fullName.orEmpty()
                    if (subtitle.isNotBlank()) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = foreground, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        if (mode != VaultCardFaceDisplayMode.HIDDEN && identifier.isNotBlank()) {
            Text(if (address == null) walletMaskedFaceIdentifier(identifier) else identifier,
                Modifier.align(BiasAlignment(-1f, .28f)).fillMaxWidth().padding(horizontal = inset),
                style = MaterialTheme.typography.titleLarge, fontFamily = if (address == null) FontFamily.Monospace else FontFamily.Default,
                fontSize = if (compact) 16.sp else 20.sp, fontWeight = FontWeight.Medium, letterSpacing = if (address == null) 1.sp else 0.sp,
                color = foreground, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (mode == VaultCardFaceDisplayMode.ALL) {
            Row(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(inset).padding(end = if (showBrand) 64.dp else 0.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Bottom) {
                Text(footerStart, Modifier.weight(1f), style = MaterialTheme.typography.labelMedium, color = foreground, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (footerEnd.isNotBlank()) Text(footerEnd, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.labelMedium, color = foreground, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (showBrand) CardBrandIcon(checkNotNull(brand), foreground, Modifier.align(Alignment.BottomEnd).padding(inset).size(width = 52.dp, height = 32.dp))
    }
}

internal fun walletMaskedFaceIdentifier(value: String): String {
    val clean = value.filterNot(Char::isWhitespace)
    return if (clean.length < 4) "••••" else "••••  ••••  ••••  ${clean.takeLast(4)}"
}
