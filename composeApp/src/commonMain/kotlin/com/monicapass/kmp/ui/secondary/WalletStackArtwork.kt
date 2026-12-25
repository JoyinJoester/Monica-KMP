package com.monicapass.kmp.ui.secondary

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextGeometricTransform
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.ui.unit.sp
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
            }.clip(RoundedCornerShape(percent = 6)).background(androidx.compose.ui.graphics.lerp(color, edge, layer * .14f)))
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
    readAttachment: suspend (String) -> ByteArray? = { state.loadSecureItemDraftAttachmentBytes(item.id, it) },
) {
    val config = item.walletCardFace()
    val bitmap = rememberWalletFaceBitmap(item.id, config, item.attachments, state, readAttachment)
    WalletFaceArtwork(item, config, bitmap, modifier, elevation, actions)
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun WalletFaceBackdrop(brand: CardBrand?, layout: VaultCardFaceLayout, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val shape = when (brand) {
        CardBrand.MASTERCARD, CardBrand.MAESTRO -> MaterialShapes.Circle
        CardBrand.UNIONPAY, CardBrand.JCB -> MaterialShapes.Clover4Leaf
        null -> MaterialShapes.Cookie9Sided
        else -> MaterialShapes.SoftBurst
    }.toShape()
    val accent = when (layout) {
        VaultCardFaceLayout.POSTER, VaultCardFaceLayout.BADGE -> colors.tertiary
        VaultCardFaceLayout.TICKET, VaultCardFaceLayout.RAIL -> colors.secondary
        VaultCardFaceLayout.CLASSIC, VaultCardFaceLayout.BRAND -> colors.primary
    }
    BoxWithConstraints(modifier.clipToBounds().background(colors.primaryContainer)) {
        val diameter = minOf(maxWidth, maxHeight)
        when (layout) {
            VaultCardFaceLayout.CLASSIC -> {
                Box(Modifier.align(Alignment.CenterEnd).offset(x = diameter * .22f, y = -diameter * .12f)
                    .size(diameter).background(accent.copy(alpha = .18f), shape))
                Box(Modifier.align(Alignment.BottomEnd).offset(x = -diameter * .32f, y = diameter * .22f)
                    .size(diameter * .76f).background(colors.tertiary.copy(alpha = .16f), shape))
            }
            VaultCardFaceLayout.BRAND -> {
                Box(Modifier.align(Alignment.BottomEnd).offset(x = diameter * .2f, y = diameter * .35f)
                    .size(diameter * 1.3f).background(accent.copy(alpha = .2f), shape))
            }
            VaultCardFaceLayout.BADGE -> {
                Box(Modifier.align(Alignment.Center).size(diameter * .9f)
                    .background(accent.copy(alpha = .14f), MaterialShapes.Cookie9Sided.toShape()))
            }
            VaultCardFaceLayout.RAIL -> {
                Box(Modifier.align(Alignment.CenterStart).fillMaxHeight().fillMaxWidth(.2f)
                    .background(accent.copy(alpha = .19f)))
                Box(Modifier.align(Alignment.BottomStart).offset(x = -diameter * .22f, y = diameter * .12f)
                    .size(diameter * .55f).background(accent.copy(alpha = .18f), shape))
            }
            VaultCardFaceLayout.TICKET -> {
                Box(Modifier.align(Alignment.CenterEnd).fillMaxHeight().fillMaxWidth(.26f)
                    .background(accent.copy(alpha = .16f)))
                Box(Modifier.align(Alignment.CenterEnd).offset(x = diameter * .18f)
                    .size(diameter * .64f).background(accent.copy(alpha = .2f), shape))
            }
            VaultCardFaceLayout.POSTER -> {
                Box(Modifier.align(Alignment.BottomEnd).offset(x = diameter * .16f, y = diameter * .24f)
                    .size(diameter).background(accent.copy(alpha = .34f), MaterialShapes.SoftBurst.toShape()))
                Box(Modifier.align(Alignment.TopEnd).offset(x = -diameter * .34f, y = -diameter * .15f)
                    .size(diameter * .44f).background(colors.primary.copy(alpha = .24f), shape))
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
) {
    val shape = RoundedCornerShape(percent = 6)
    val colors = MaterialTheme.colorScheme
    val layout = config?.layout ?: VaultCardFaceLayout.CLASSIC
    val mode = config?.displayMode ?: VaultCardFaceDisplayMode.ALL
    val matched = config?.autoMatch != false
    val brightness = (config?.brightness ?: 100).coerceIn(50, 150)
    val photo = bitmap != null && !matched
    val bank = item.bankCard
    val doc = item.document
    val address = item.billingAddress
    val brand = bank?.let { walletCardBrand(it, item.title) }
    val showBrand = brand != null && config?.showBrandIcon != false && mode != VaultCardFaceDisplayMode.HIDDEN
    val subtitle = bank?.bankName ?: doc?.issuedBy ?: address?.fullName.orEmpty()
    val holder = bank?.cardholderName ?: doc?.fullName
        ?: listOfNotNull(address?.city, address?.stateProvince).filter(String::isNotBlank).joinToString(" ")
    val expiry = bank?.let { listOf(it.expiryMonth, it.expiryYear).filter(String::isNotBlank).joinToString("/") }
        ?: doc?.let { it.walletFields["serviceNumber"].orEmpty().ifBlank { it.expiryDate } }
        ?: listOfNotNull(address?.postalCode, address?.country).filter(String::isNotBlank).joinToString(" ")
    BoxWithConstraints(modifier.shadow(elevation, shape).clip(shape).background(colors.surfaceContainerHigh)) {
        val scale = LocalDensity.current.fontScale
        val compact = maxWidth < 320.dp * scale || maxHeight < 185.dp * scale
        val inset = if (compact) 12.dp else 18.dp
        val full = mode == VaultCardFaceDisplayMode.ALL
        val identifier = when {
            bank != null && bank.cardNumber.isNotBlank() -> if (compact || layout != VaultCardFaceLayout.CLASSIC) {
                walletCardSuffix(bank.cardNumber)
            } else walletMaskedFaceIdentifier(bank.cardNumber)
            doc != null && doc.documentNumber.isNotBlank() -> maskDocumentNumberForPreview(doc.documentNumber, doc.documentType)
            address != null && full -> listOf(address.streetAddress, address.apartment).filter(String::isNotBlank).joinToString(" ")
            address != null && mode == VaultCardFaceDisplayMode.CARD_NUMBER_ONLY -> address.streetAddress
            else -> ""
        }
        val baseColor = if (matched) colors.primaryContainer else colors.surfaceContainerHigh
        val bg = baseColor.copy(
            red = (baseColor.red * brightness / 100f).coerceAtMost(1f),
            green = (baseColor.green * brightness / 100f).coerceAtMost(1f),
            blue = (baseColor.blue * brightness / 100f).coerceAtMost(1f),
        )
        val ink = when {
            photo -> Color.White
            brightness != 100 -> if (bg.luminance() > .22f) Color.Black else Color.White
            matched -> colors.onPrimaryContainer
            else -> colors.onSurface
        }
        Box(Modifier.matchParentSize().artworkBrightness(brightness / 100f)
            .walletArtworkBlur(((config?.blur ?: 0).coerceIn(0, 100) * .18f).dp).background(baseColor)) {
            if (matched) WalletFaceBackdrop(brand, layout, Modifier.fillMaxSize())
            else if (bitmap != null) WalletFaceImage(bitmap, config, Modifier.fillMaxSize(), onCropChange)
        }
        if (photo && mode != VaultCardFaceDisplayMode.HIDDEN) {
            Box(Modifier.matchParentSize().background(Brush.verticalGradient(listOf(
                Color.Black.copy(alpha = .56f), Color.Black.copy(alpha = .36f), Color.Black.copy(alpha = .56f),
            ))))
        }
        val rail = layout == VaultCardFaceLayout.RAIL
        val badge = layout == VaultCardFaceLayout.BADGE
        val branded = layout == VaultCardFaceLayout.BRAND
        val ticket = layout == VaultCardFaceLayout.TICKET
        val poster = layout == VaultCardFaceLayout.POSTER
        val symbol = when {
            doc != null -> MonicaIcons.Field.identityDocument
            address != null -> MonicaIcons.Field.source
            else -> MonicaIcons.Navigation.wallet
        }
        val titleStyle = if (branded && !compact) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleMedium
        val weight = FontWeight((config?.fontWeight ?: 600).coerceIn(300, 900))
        val stretch = TextGeometricTransform(scaleX = (config?.fontWidth ?: 100).coerceIn(50, 150) / 100f)
        val railWidth = if (rail) maxWidth * .2f else 0.dp
        if (rail && (full || showBrand)) {
            Box(Modifier.width(railWidth).fillMaxHeight(), contentAlignment = Alignment.Center) {
                if (showBrand) CardBrandIcon(checkNotNull(brand), ink, Modifier.padding(4.dp).size(48.dp, 28.dp))
                else Icon(symbol, null, Modifier.size(28.dp), tint = ink)
            }
        }
        Column(Modifier.fillMaxSize().padding(start = railWidth).padding(inset)) {
            if (full || actions != null) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (full) {
                        if (branded && showBrand) {
                            CardBrandIcon(checkNotNull(brand), ink, Modifier.size(if (compact) 44.dp else 68.dp, if (compact) 26.dp else 40.dp))
                        } else if (brand == null && !compact && !rail && !ticket && !badge) {
                            Icon(symbol, null, Modifier.size(24.dp), tint = ink)
                        }
                        Column(Modifier.weight(1f), horizontalAlignment = if (badge) Alignment.CenterHorizontally else Alignment.Start) {
                            Text(item.title, style = titleStyle.copy(textGeometricTransform = stretch), fontWeight = weight,
                                color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (!compact && subtitle.isNotBlank() && subtitle != item.title) {
                                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = ink,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    } else Spacer(Modifier.weight(1f))
                    actions?.invoke()
                }
            }
            if (mode == VaultCardFaceDisplayMode.HIDDEN) return@Column
            Row(Modifier.weight(1f).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (ticket) {
                    Surface(shape = RoundedCornerShape(12.dp), color = ink.copy(alpha = .13f)) {
                        Icon(symbol, null, Modifier.padding(8.dp).size(22.dp), tint = ink)
                    }
                    VerticalDivider(Modifier.fillMaxHeight(.65f), color = ink.copy(alpha = .45f))
                }
                val numberSize = when {
                    poster && bank != null -> if (compact) 28.sp else 52.sp
                    rail && bank != null -> if (compact) 24.sp else 36.sp
                    compact -> 16.sp
                    else -> 22.sp
                }
                Column(Modifier.weight(1f), horizontalAlignment = if (badge) Alignment.CenterHorizontally else Alignment.Start) {
                    if (badge && !compact && full) {
                        if (showBrand) CardBrandIcon(checkNotNull(brand), ink, Modifier.size(56.dp, 32.dp))
                        else Icon(symbol, null, Modifier.size(32.dp), tint = ink)
                        Spacer(Modifier.height(6.dp))
                    }
                    val numberModifier = if (badge) Modifier.background(ink.copy(alpha = .12f), RoundedCornerShape(50))
                        .padding(horizontal = 14.dp, vertical = 5.dp) else Modifier.fillMaxWidth()
                    Text(identifier, numberModifier, color = ink, maxLines = 1,
                        overflow = if (bank != null) TextOverflow.StartEllipsis else TextOverflow.Ellipsis,
                        textAlign = if (badge) TextAlign.Center else TextAlign.Start,
                        style = MaterialTheme.typography.titleLarge.copy(textGeometricTransform = stretch, lineHeight = androidx.compose.ui.unit.TextUnit.Unspecified),
                        autoSize = TextAutoSize.StepBased(minFontSize = 11.sp, maxFontSize = numberSize, stepSize = 1.sp),
                        fontFamily = if (address == null && !poster) FontFamily.Monospace else FontFamily.Default,
                        fontWeight = weight)
                }
                if (ticket && showBrand) CardBrandIcon(checkNotNull(brand), ink, Modifier.size(46.dp, 28.dp))
            }
            val footerBrand = showBrand && !ticket && !rail && !(branded && full) && !(badge && !compact && full)
            if (full || footerBrand) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (full) {
                        Text(holder, Modifier.weight(1f), style = MaterialTheme.typography.labelMedium,
                            color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (expiry.isNotBlank()) Text(expiry, Modifier.weight(1f, fill = false),
                            style = MaterialTheme.typography.labelMedium, color = ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    } else Spacer(Modifier.weight(1f))
                    if (footerBrand) CardBrandIcon(checkNotNull(brand), ink, Modifier.size(48.dp, 28.dp))
                }
            }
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
