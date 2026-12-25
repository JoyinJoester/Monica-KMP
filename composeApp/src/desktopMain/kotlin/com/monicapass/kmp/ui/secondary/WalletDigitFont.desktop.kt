package com.monicapass.kmp.ui.secondary

import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.platform.Typeface
import com.monicapass.kmp.ui.GOOGLE_SANS_FLEX_RESOURCE
import org.jetbrains.skia.Data
import org.jetbrains.skia.FontMgr
import org.jetbrains.skia.FontVariation as SkiaVariation

private val walletFont by lazy {
    val bytes = checkNotNull(WalletFaceTemplate::class.java.getResourceAsStream("/$GOOGLE_SANS_FLEX_RESOURCE"))
        .use { it.readBytes() }
    Data.makeFromBytes(bytes).use { checkNotNull(FontMgr.default.makeFromData(it)) }
}

@OptIn(ExperimentalTextApi::class)
internal actual fun walletDigitFont(settings: FontVariation.Settings): FontFamily {
    // Compose Desktop's resource cache key omits axes. Register each instance with its own alias.
    val axes = settings.settings.map { SkiaVariation(it.axisName, it.toVariationValue(null)) }
    val alias = "MonicaWallet-" + axes.joinToString("-") { it.tag + it.value }
    return FontFamily(Typeface(walletFont.makeClone(axes.toTypedArray()), alias))
}
