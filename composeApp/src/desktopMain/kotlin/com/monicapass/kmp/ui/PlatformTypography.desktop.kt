package com.monicapass.kmp.ui

import androidx.compose.material3.Typography
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font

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
private val headingFont by lazy { flexFamily(30f, 24f) }
private val displayFont by lazy { flexFamily(40f, 36f) }

internal actual fun platformTypography(base: Typography): Typography = base.copy(
    displayLarge = base.displayLarge.copy(fontFamily = displayFont),
    displayMedium = base.displayMedium.copy(fontFamily = displayFont),
    displaySmall = base.displaySmall.copy(fontFamily = displayFont),
    headlineLarge = base.headlineLarge.copy(fontFamily = headingFont),
    headlineMedium = base.headlineMedium.copy(fontFamily = headingFont),
    headlineSmall = base.headlineSmall.copy(fontFamily = headingFont),
    titleLarge = base.titleLarge.copy(fontFamily = headingFont),
    titleMedium = base.titleMedium.copy(fontFamily = headingFont),
    titleSmall = base.titleSmall.copy(fontFamily = headingFont),
    bodyLarge = base.bodyLarge.copy(fontFamily = bodyFont),
    bodyMedium = base.bodyMedium.copy(fontFamily = bodyFont),
    bodySmall = base.bodySmall.copy(fontFamily = bodyFont),
    labelLarge = base.labelLarge.copy(fontFamily = bodyFont),
    labelMedium = base.labelMedium.copy(fontFamily = bodyFont),
    labelSmall = base.labelSmall.copy(fontFamily = bodyFont),
)
