package com.monicapass.kmp.ui

import androidx.compose.material3.Typography
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font
import androidx.compose.ui.unit.sp

internal const val GOOGLE_SANS_FLEX_RESOURCE = "fonts/google-sans-flex/GoogleSansFlex.ttf"

@OptIn(ExperimentalTextApi::class)
internal fun googleSansFlexFont(weight: FontWeight, style: FontStyle, roundness: Float, opticalSize: Float) = Font(
    resource = GOOGLE_SANS_FLEX_RESOURCE, weight = weight, style = style,
    variationSettings = FontVariation.Settings(
        FontVariation.Setting("wght", weight.weight.toFloat()),
        FontVariation.Setting("wdth", 100f),
        FontVariation.Setting("ROND", roundness),
        FontVariation.Setting("opsz", opticalSize),
        FontVariation.Setting("slnt", if (style == FontStyle.Italic) -10f else 0f),
    ),
)

private fun flexFamily(roundness: Float, opticalSize: Float) = FontFamily(
    (100..900 step 100).flatMap { weight ->
        listOf(FontStyle.Normal, FontStyle.Italic).map { style ->
            googleSansFlexFont(FontWeight(weight), style, roundness, opticalSize)
        }
    },
)

private val bodyFont by lazy { flexFamily(15f, 16f) }
private val labelFont by lazy { flexFamily(22f, 14f) }
private val headingFont by lazy { flexFamily(34f, 24f) }
private val displayFont by lazy { flexFamily(46f, 36f) }

internal actual fun platformTypography(base: Typography): Typography = base.copy(
    displayLarge = base.displayLarge.copy(fontFamily = displayFont, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp),
    displayMedium = base.displayMedium.copy(fontFamily = displayFont, fontWeight = FontWeight.Bold, letterSpacing = (-0.25).sp),
    displaySmall = base.displaySmall.copy(fontFamily = displayFont, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.2).sp),
    headlineLarge = base.headlineLarge.copy(fontFamily = headingFont, fontWeight = FontWeight.Bold, letterSpacing = (-0.25).sp),
    headlineMedium = base.headlineMedium.copy(fontFamily = headingFont, fontWeight = FontWeight.Bold, letterSpacing = (-0.15).sp),
    headlineSmall = base.headlineSmall.copy(fontFamily = headingFont, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.1).sp),
    titleLarge = base.titleLarge.copy(fontFamily = headingFont, fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
    titleMedium = base.titleMedium.copy(fontFamily = headingFont, fontWeight = FontWeight.SemiBold, letterSpacing = 0.1.sp),
    titleSmall = base.titleSmall.copy(fontFamily = headingFont, fontWeight = FontWeight.SemiBold, letterSpacing = 0.1.sp),
    bodyLarge = base.bodyLarge.copy(fontFamily = bodyFont),
    bodyMedium = base.bodyMedium.copy(fontFamily = bodyFont),
    bodySmall = base.bodySmall.copy(fontFamily = bodyFont),
    labelLarge = base.labelLarge.copy(fontFamily = labelFont, fontWeight = FontWeight.SemiBold),
    labelMedium = base.labelMedium.copy(fontFamily = labelFont, fontWeight = FontWeight.Medium),
    labelSmall = base.labelSmall.copy(fontFamily = labelFont, fontWeight = FontWeight.Medium),
)
