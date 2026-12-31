package com.monicapass.kmp.ui.secondary

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.*
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.*
import com.monicapass.kmp.domain.VaultCardFaceConfig
import com.monicapass.kmp.domain.VaultCardFaceLayout as FaceLayout
import com.monicapass.kmp.domain.VaultCardFaceDisplayMode
import monica_kmp.composeapp.generated.resources.Res
import monica_kmp.composeapp.generated.resources.app_name

internal data class FacePalette(val background: Color, val foreground: Color, val accent: Color)

internal val FaceLayout.palette: FacePalette?
    get() = when (this) {
        FaceLayout.BRAND, FaceLayout.CLASSIC -> null
        FaceLayout.TICKET -> FacePalette(Color(0xff103f39), Color(0xfffff9df), Color(0xffc6fa73))
        FaceLayout.POSTER -> FacePalette(Color(0xff212020), Color(0xfffff1e7), Color(0xfff7adff))
        FaceLayout.BADGE -> FacePalette(Color(0xff422851), Color(0xfffff3fc), Color(0xffffbd96))
        FaceLayout.RAIL -> FacePalette(Color(0xff25294f), Color(0xfff5f1ff), Color(0xff9ae9ff))
    }

internal expect fun walletDigitFont(settings: FontVariation.Settings): FontFamily

@Composable
private fun cardFont(weight: Int, width: Int, roundness: Int = 0, slant: Int = 0) =
    remember(weight, width, roundness, slant) {
        walletDigitFont(FontVariation.Settings(
            FontVariation.Setting("wght", weight.coerceIn(100, 1000).toFloat()),
            FontVariation.Setting("wdth", width.coerceIn(25, 151).toFloat()),
            FontVariation.Setting("ROND", roundness.toFloat()),
            FontVariation.Setting("slnt", slant.toFloat()),
            FontVariation.Setting("opsz", 72f),
        ))
    }

@Composable
internal fun WalletLettering(
    pass: CardFacePreviewData, style: VaultCardFaceConfig, ink: Color, accent: Color, shadow: Shadow?,
    reservedTopEndWidth: Dp, compact: Boolean,
    listItemId: String?,
) {
    val font = cardFont(style.fontWeight, style.fontWidth)
    val theme = MaterialTheme.typography
    val digits = theme.labelLarge.copy(fontFamily = font, fontWeight = FontWeight.Normal,
        textDirection = TextDirection.Ltr, letterSpacing = 0.sp, shadow = shadow)
    val title = theme.titleMedium.copy(fontWeight = FontWeight.Bold, shadow = shadow)
    val caption = theme.labelLarge.copy(shadow = shadow)
    val all = style.displayMode == VaultCardFaceDisplayMode.ALL
    val showIssuer = !style.hideSubtitle && pass.subtitle.isNotBlank() && all
    val holder = !style.hideFooterStart && pass.footerStart.isNotBlank()
    val expiry = !style.hideFooterEnd && pass.footerEnd.isNotBlank()
    val suffix = pass.suffix
    val fullNumber = pass.identifier
    val name = pass.title
    val issuer = pass.subtitle
    val person = pass.footerStart

    @Composable fun symbol(size: Int = 30) {
        Box(Modifier.size(size.dp).background(ink.copy(.15f), RoundedCornerShape((size / 3).dp)), Alignment.Center) {
            Icon(pass.icon, null, Modifier.size((size * .62f).dp), ink)
        }
    }
    @Composable fun number(text: String, points: Int, face: FontFamily = font, color: Color = ink) {
        Text(text, color = color, overflow = TextOverflow.Ellipsis,
            style = digits.copy(fontFamily = face, fontSize = points.sp, lineHeight = (points * 1.12f).sp), maxLines = 1)
    }
    @Composable fun heading(icon: Boolean = true, subtitle: Boolean = showIssuer) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            if (icon) symbol()
            Column {
                Text(name, color = ink, style = title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (subtitle) Text(issuer, color = ink, style = caption.copy(fontSize = 12.sp), maxLines = 1)
            }
        }
    }
    @Composable fun networkMark() {
        if (style.showBrandIcon && pass.brand != null && pass.brand != CardBrand.UNKNOWN) {
            WalletNetworkMark(pass.brand, ink, Modifier.size(48.dp, 28.dp))
        }
    }
    @Composable fun identifier() {
        if (pass.isMaskedIdentifier) {
            val tail = if (listItemId != null) Modifier.testTag("wallet-tail-$listItemId") else Modifier
            Text(if (all) pass.shortIdentifier else fullNumber, tail.width(IntrinsicSize.Max), color = ink,
                style = digits, softWrap = false, maxLines = 1)
        } else {
            number(suffix, 14)
        }
    }
    @Composable fun identity(stacked: Boolean = false) {
        if (!all) {
            identifier()
        } else if (stacked) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                symbol()
                Column(Modifier.weight(1f)) {
                    heading(icon = false, subtitle = false)
                    identifier()
                }
            }
        } else {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.weight(1f)) { heading(subtitle = false) }
                if (pass.isMaskedIdentifier) identifier() else Box(Modifier.weight(1f)) { identifier() }
            }
        }
    }
    @Composable fun metadata() {
        if (all) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.weight(1f)) {
                if (holder) Text(person, color = ink, style = caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (expiry) number(pass.footerEnd, 14)
        }
    }
    if (compact) {
        Box(Modifier.fillMaxWidth().height(WalletLayeredHeaderHeight).padding(horizontal = 14.dp), Alignment.Center) { identity() }
        return
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // A common design width scales the entire composition, including gallery thumbnails.
        val density = LocalDensity.current
        val factor = maxWidth.value / 328f
        if (factor <= 0f) return@BoxWithConstraints
        val reserved = reservedTopEndWidth / factor
        CompositionLocalProvider(LocalDensity provides Density(density.density * factor, density.fontScale.coerceAtMost(1.2f))) {
            Box(Modifier.fillMaxSize()) {
                when (style.layout) {
                    FaceLayout.BRAND -> {
                        // Leave the full title width available beside favorites, drag handles and stack controls.
                        if (!all && listItemId != null) {
                            Box(Modifier.align(Alignment.CenterStart).padding(horizontal = 18.dp)) { identifier() }
                        } else {
                            Box(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 11.dp).padding(end = reserved)) {
                                identity(stacked = fullNumber.isNotBlank() && (reserved > 64.dp ||
                                    (listItemId != null && (!pass.isMaskedIdentifier || density.fontScale > 1.1f))))
                            }
                        }
                        if (all) {
                            Row(Modifier.align(Alignment.BottomStart).padding(18.dp),
                                verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text(if (showIssuer) issuer else stringResource(Res.string.app_name), Modifier.weight(1f), ink,
                                    style = theme.headlineSmall.copy(shadow = shadow),
                                    fontFamily = if (showIssuer) FontFamily.Default else cardFont(800, 98, 38),
                                    fontWeight = if (showIssuer) FontWeight.Bold else FontWeight.Normal,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                                networkMark()
                            }
                            Box(Modifier.align(Alignment.BottomStart).padding(start = 18.dp, end = 18.dp, bottom = 57.dp)) { metadata() }
                        } else Box(Modifier.align(Alignment.BottomStart).padding(18.dp)) { networkMark() }
                    }
                    FaceLayout.CLASSIC -> {
                        Column(Modifier.fillMaxSize().padding(18.dp)) {
                            Row(Modifier.padding(end = reserved), verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.weight(1f)) { if (all) heading() }
                                networkMark()
                            }
                            Spacer(Modifier.weight(1f))
                            number(fullNumber, 20)
                            if (all) {
                                Spacer(Modifier.height(16.dp))
                                HorizontalDivider(color = ink.copy(.32f))
                                Spacer(Modifier.height(10.dp))
                                metadata()
                            }
                        }
                    }
                    FaceLayout.TICKET -> {
                        Row(Modifier.fillMaxSize()) {
                            Column(Modifier.weight(1f).fillMaxHeight().padding(16.dp)) {
                                if (all) symbol(38)
                                Spacer(Modifier.weight(1f))
                                if (all) heading(icon = false)
                                Spacer(Modifier.height(10.dp))
                                metadata()
                            }
                            Canvas(Modifier.fillMaxHeight().width(1.dp)) {
                                drawLine(ink.copy(.6f), Offset.Zero, Offset(0f, size.height), 1.dp.toPx(),
                                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 4.dp.toPx())))
                            }
                            Box(Modifier.width(112.dp).fillMaxHeight().background(accent.copy(.14f)), Alignment.Center) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    number(suffix.take(2), 42, cardFont(style.fontWeight - 230, style.fontWidth - 18))
                                    number(suffix.drop(2), 42, cardFont(style.fontWeight + 350, style.fontWidth + 10, 90), accent)
                                }
                                Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp)) { networkMark() }
                            }
                        }
                    }
                    FaceLayout.POSTER -> {
                        Column(Modifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 12.dp)) {
                            Row(Modifier.padding(end = reserved), verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.weight(1f)) { if (all) heading(icon = false) }
                                networkMark()
                            }
                            PosterNumber(suffix, style, digits, ink, accent, Modifier.weight(1f).fillMaxWidth())
                            metadata()
                        }
                    }
                    FaceLayout.BADGE -> {
                        Column(Modifier.fillMaxSize().padding(14.dp), horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center) {
                            if (all) {
                                Box(Modifier.size(52.dp).border(1.dp, accent.copy(.7f), CircleShape)
                                    .background(ink.copy(.14f), CircleShape), Alignment.Center) {
                                    Icon(pass.icon, null, Modifier.size(30.dp), accent)
                                }
                                Spacer(Modifier.height(4.dp))
                                Text(if (holder) person else name, color = ink, style = title.copy(fontSize = 20.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (holder || showIssuer) Text(listOfNotNull(name.takeIf { holder }, issuer.takeIf { showIssuer })
                                    .joinToString(" · "), color = ink, style = caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Spacer(Modifier.height(8.dp))
                            }
                            Row(Modifier.background(ink.copy(.15f), CircleShape).padding(horizontal = 14.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                number(suffix, 18, cardFont(style.fontWeight + 180, style.fontWidth, 100), accent)
                                if (all && expiry) number(pass.footerEnd, 14)
                            }
                        }
                        Box(Modifier.align(Alignment.TopEnd).padding(14.dp).padding(end = reserved)) { networkMark() }
                    }
                    FaceLayout.RAIL -> {
                        Row(Modifier.fillMaxSize()) {
                            Column(Modifier.fillMaxHeight().width(76.dp).background(accent.copy(.18f)).padding(vertical = 16.dp),
                                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.SpaceBetween) {
                                if (all) symbol(42)
                                networkMark()
                            }
                            Column(Modifier.weight(1f).fillMaxHeight().padding(16.dp)) {
                                if (all) Box(Modifier.padding(end = reserved)) { heading(icon = false) }
                                Spacer(Modifier.weight(1f))
                                number(suffix, 36, cardFont(style.fontWeight + 280, style.fontWidth - 26, 40, -10), accent)
                                Spacer(Modifier.height(6.dp))
                                metadata()
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun PosterShapes() {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        if (maxWidth <= 0.dp) return@BoxWithConstraints
        CompositionLocalProvider(LocalDensity provides Density(density.density * (maxWidth.value / 328f))) {
            PosterDecorations()
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PosterDecorations() {
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.align(Alignment.BottomEnd).offset(x = 31.dp, y = 37.dp).size(180.dp)
            .rotate(-12f).background(Color(0xff4b2b54), MaterialShapes.SoftBurst.toShape()))
        Box(Modifier.align(Alignment.TopCenter).offset(x = 20.dp, y = 10.dp).size(width = 37.dp, height = 26.dp)
            .rotate(-23f).background(Color(0xffae8ac9), MaterialShapes.Pill.toShape()))
        Box(Modifier.align(Alignment.BottomCenter).offset(x = (-26).dp, y = (-13).dp).size(23.dp)
            .rotate(16f).background(Color(0xffed9695), MaterialShapes.Cookie6Sided.toShape()))
    }
}

@Composable
private fun PosterNumber(code: String, style: VaultCardFaceConfig, digits: TextStyle, ink: Color, accent: Color, modifier: Modifier) {
    if (code.isBlank()) {
        Spacer(modifier)
        return
    }
    val first = cardFont(style.fontWeight - 300, style.fontWidth - 42)
    val last = cardFont(style.fontWeight + 380, style.fontWidth + 25, 100, -8)
    val number = remember(code, first, last, ink, accent) {
        buildAnnotatedString {
            withStyle(SpanStyle(color = ink, fontFamily = first)) { append(code.take(2)) }
            withStyle(SpanStyle(color = accent, fontFamily = last)) { append(code.drop(2)) }
        }
    }
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(modifier, contentAlignment = Alignment.CenterStart) {
        val density = LocalDensity.current
        val preferred = digits.copy(fontSize = 84.sp, lineHeight = 94.sp)
        val measured = measurer.measure(number, preferred, softWrap = false, maxLines = 1).size
        // Keep the two faces on one baseline and leave room for the slanted stroke overhang.
        val scale = with(density) {
            minOf(1f, (maxWidth - 3.dp).toPx() / measured.width, maxHeight.toPx() / measured.height)
                .coerceAtLeast(.01f)
        }
        Text(number, style = preferred.copy(fontSize = preferred.fontSize * scale, lineHeight = preferred.lineHeight * scale),
            softWrap = false, maxLines = 1)
    }
}
