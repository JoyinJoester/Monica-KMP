package com.monicapass.kmp.ui.secondary

import com.monicapass.kmp.ui.components.selectionBadgeShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CreditCard
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.withSaveLayer
import androidx.compose.ui.platform.LocalDensity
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
            }.clip(WalletCardCornerShape).background(androidx.compose.ui.graphics.lerp(color, edge, layer * .14f)))
        }
    }
}

@Composable
internal fun WalletStackFace(
    item: VaultSecureItem,
    state: VaultAppState,
    modifier: Modifier = Modifier,
    elevation: Dp = 2.dp,
    actions: (@Composable () -> Unit)? = null,
    compact: Boolean = LocalWalletStackCompact.current,
    readAttachment: suspend (String) -> ByteArray? = { state.loadSecureItemDraftAttachmentBytes(item.id, it) },
) {
    val config = item.walletCardFace()
    val bitmap = rememberWalletFaceBitmap(item.id, config, item.attachments, state, readAttachment)
    WalletFaceArtwork(item, config, bitmap, modifier, elevation, actions, compact = compact)
}

/** Only already-masked numbers are passed to typography and accessibility text. */
internal data class CardFacePreviewData(
    val title: String,
    val subtitle: String,
    val identifier: String,
    val shortIdentifier: String,
    val suffix: String,
    val footerStart: String,
    val footerEnd: String,
    val isMaskedIdentifier: Boolean,
    val brand: CardBrand?,
    val icon: ImageVector,
)

private fun VaultSecureItem.faceData(style: VaultCardFaceConfig, template: WalletFaceTemplate?): CardFacePreviewData {
    val bank = bankCard
    val doc = document
    val address = billingAddress
    val identifier = when {
        bank != null -> bank.cardNumber.takeIf(String::isNotBlank)?.let(::walletMaskedFaceIdentifier).orEmpty()
        doc != null -> doc.documentNumber.trim().takeIf(String::isNotBlank)?.let {
            val masked = maskDocumentNumberForPreview(it, doc.documentType)
            if (masked.count { char -> char != '•' } >= it.length) "••••" else masked
        }.orEmpty()
        address != null && style.displayMode == VaultCardFaceDisplayMode.CARD_NUMBER_ONLY -> address.streetAddress
        address != null -> listOf(address.streetAddress, address.apartment).filter(String::isNotBlank).joinToString(" ")
        else -> ""
    }
    val short = when {
        bank != null && identifier.isNotEmpty() -> walletCardSuffix(bank.cardNumber)
        doc != null -> identifier.takeLast(4)
        else -> identifier
    }
    return CardFacePreviewData(
        title = title,
        subtitle = bank?.bankName ?: doc?.issuedBy ?: address?.fullName.orEmpty(),
        identifier = identifier,
        shortIdentifier = short,
        suffix = if (bank != null) short.takeLast(4) else identifier,
        footerStart = bank?.cardholderName ?: doc?.fullName
            ?: listOfNotNull(address?.city, address?.stateProvince).filter(String::isNotBlank).joinToString(" "),
        footerEnd = bank?.let { listOf(it.expiryMonth, it.expiryYear).filter(String::isNotBlank).joinToString("/") }
            ?: doc?.let { it.walletFields["serviceNumber"].orEmpty().ifBlank { it.expiryDate } }
            ?: listOfNotNull(address?.postalCode, address?.country).filter(String::isNotBlank).joinToString(" "),
        brand = bank?.let { walletCardBrand(it, title) },
        isMaskedIdentifier = bank != null || doc != null,
        icon = template?.icon ?: when {
            doc != null -> MonicaIcons.Field.identityDocument
            address != null -> MonicaIcons.Field.source
            else -> Icons.Rounded.CreditCard
        },
    )
}

private fun VaultSecureItem.faceTemplate(style: VaultCardFaceConfig): WalletFaceTemplate? = when {
    !style.autoMatch -> WalletFaceTemplate.entries.firstOrNull { it.name == style.template }
    document?.walletTemplate == "TRAVEL" -> WalletFaceTemplate.Travel
    document?.walletTemplate == "REWARDS" -> WalletFaceTemplate.Cafe
    document != null -> WalletFaceTemplate.Membership
    billingAddress != null -> WalletFaceTemplate.Dusk
    else -> WalletFaceTemplate.Bank
}

/** The detail pane owns the full artwork. List previews reuse its template and masking rules. */
@Composable
internal fun WalletSplitIdentity(item: VaultSecureItem, active: Boolean, modifier: Modifier = Modifier) {
    val style = item.walletCardFace() ?: defaultWalletCardFaceConfig()
    val template = item.faceTemplate(style)
    val palette = style.layout.palette?.takeIf { style.autoMatch }
    val tone = palette?.background ?: template?.tone ?: MaterialTheme.colorScheme.primary
    val ink = if (tone.luminance() > .32f) Color(0xff182316) else Color.White
    val face = remember(item, style) { item.faceData(style, template) }
    Row(modifier, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(58.dp, 42.dp).clip(RoundedCornerShape(12.dp)).background(tone), Alignment.Center) {
            if (palette == null) template?.Background(Modifier.fillMaxSize())
            Box(Modifier.size(32.dp).background(ink.copy(alpha = .18f), selectionBadgeShape(active)), Alignment.Center) {
                Icon(face.icon, null, Modifier.size(19.dp), tint = ink)
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(face.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (face.shortIdentifier.isNotBlank() && face.isMaskedIdentifier) {
                Text(face.shortIdentifier, Modifier.testTag("wallet-tail-${item.id}"),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            } else if (!style.hideSubtitle && face.subtitle.isNotBlank() && face.subtitle != face.title) {
                Text(face.subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
internal fun WalletFaceArtwork(
    item: VaultSecureItem,
    config: VaultCardFaceConfig?,
    bitmap: ImageBitmap?,
    modifier: Modifier,
    elevation: Dp = 0.dp,
    actions: (@Composable () -> Unit)? = null,
    onCropChange: ((VaultCardFaceConfig) -> Unit)? = null,
    compact: Boolean = false,
) {
    val style = config ?: defaultWalletCardFaceConfig()
    val template = item.faceTemplate(style)
    val photo = bitmap?.takeIf { !style.autoMatch && template == null && style.imageAttachmentName.isNotBlank() }
    val hidden = style.displayMode == VaultCardFaceDisplayMode.HIDDEN
    val palette = style.layout.palette?.takeIf { style.autoMatch && !hidden }
    val base = palette?.background ?: template?.tone ?: MaterialTheme.colorScheme.surfaceContainerHighest
    val gain = style.brightness.coerceIn(50, 150) / 100f
    val adjusted = Color((base.red * gain).coerceAtMost(1f), (base.green * gain).coerceAtMost(1f),
        (base.blue * gain).coerceAtMost(1f))
    val ink = if (photo == null && adjusted.luminance() > .32f) Color(0xff182316) else palette?.foreground ?: Color.White
    val shape = WalletCardCornerShape
    Box(modifier.shadow(elevation, shape).clip(shape).background(adjusted)) {
        Box(Modifier.matchParentSize().artworkBrightness(gain)
            .walletArtworkBlur((style.blur.coerceIn(0, 100) * .18f).dp).background(base)) {
            when {
                photo != null -> WalletFaceImage(photo, style, Modifier.fillMaxSize(), onCropChange)
                palette == null && template != null -> template.Background(Modifier.fillMaxSize())
                style.layout == VaultCardFaceLayout.POSTER && style.autoMatch -> PosterShapes()
            }
        }
        var actionWidth by remember { mutableIntStateOf(0) }
        if (!hidden) {
            if (photo != null) {
                Box(Modifier.matchParentSize().background(Brush.verticalGradient(
                    0f to Color.Black.copy(.4f), .35f to Color.Transparent, 1f to Color.Black.copy(.56f),
                )))
            }
            val shadow = if (photo != null) Shadow(Color.Black.copy(.85f), Offset(0f, 1.5f), 5f) else null
            val reserved = with(LocalDensity.current) { if (actions == null) 0.dp else actionWidth.toDp() + 6.dp }
            WalletLettering(item.faceData(style, template), style, ink, palette?.accent ?: ink, shadow, reserved, compact,
                listItemId = item.id.takeIf { actions != null })
        }
        if (actions != null) {
            Box(Modifier.align(Alignment.TopEnd).padding(6.dp).onSizeChanged { actionWidth = it.width }) { actions() }
        }
    }
}

private val supportsArtworkBlur = BlurEffect(1f, 1f).isSupported()

private fun Modifier.walletArtworkBlur(radius: Dp): Modifier = when {
    radius <= 0.dp -> this
    supportsArtworkBlur -> blur(radius)
    else -> legacyWalletBlur(radius)
}

// Android 8–11 has no RenderEffect. Composite the opaque backdrop in two passes
// with a symmetric binomial kernel. The sharp text and controls are separate siblings.
internal fun Modifier.legacyWalletBlur(radius: Dp): Modifier = clipToBounds().drawWithCache {
    val source = obtainGraphicsLayer()
    val horizontal = obtainGraphicsLayer()
    val step = radius.toPx() / 2f
    val bounds = Rect(Offset.Zero, size)
    val paint = Paint()
    val weights = intArrayOf(15, 6, 1)
    fun DrawScope.pass(layer: GraphicsLayer, dx: Float, dy: Float) {
        drawLayer(layer)
        var total = 20
        for (index in weights.indices) {
            val weight = weights[index]
            for (direction in -1..1 step 2) {
                total += weight
                paint.alpha = weight.toFloat() / total
                val offset = (index + 1) * direction
                drawContext.canvas.withSaveLayer(bounds, paint) {
                    translate(dx * offset, dy * offset) { drawLayer(layer) }
                }
            }
        }
    }
    onDrawWithContent {
        source.record { this@onDrawWithContent.drawContent() }
        horizontal.record { pass(source, step, 0f) }
        pass(horizontal, 0f, step)
    }
}

// Change the RGB gain of the artwork only. The overlay and typography stay sharp.
private fun Modifier.artworkBrightness(gain: Float): Modifier {
    if (gain == 1f) return this
    return drawWithCache {
        val matrix = ColorMatrix().apply { setToScale(gain, gain, gain, 1f) }
        val paint = Paint().apply { colorFilter = ColorFilter.colorMatrix(matrix) }
        val bounds = Rect(Offset.Zero, size)
        onDrawWithContent {
            drawContext.canvas.withSaveLayer(bounds, paint) { this@onDrawWithContent.drawContent() }
        }
    }
}

internal fun walletMaskedFaceIdentifier(value: String): String {
    val digits = value.filter(Char::isDigit)
    return if (digits.length <= 4) "••••" else "••••  ••••  ••••  ${digits.takeLast(4)}"
}
