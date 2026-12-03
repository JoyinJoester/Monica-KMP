package com.monicapass.kmp.ui

import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.monicapass.kmp.domain.CustomColorSeeds
import com.monicapass.kmp.presentation.VaultColorScheme
import com.monicapass.kmp.presentation.VaultThemeMode
import com.monicapass.kmp.ui.theme.monicaPalette

val LocalReduceAnimations = compositionLocalOf { false }

// Exact original Type.kt typography; do not globally remove Material letter spacing.
private val MonicaTypography = Typography(bodyLarge = TextStyle(
    fontFamily = FontFamily.Default, fontWeight = FontWeight.Normal,
    fontSize = 16.sp, lineHeight = 24.sp, letterSpacing = 0.5.sp,
))

private val MonicaExpressiveShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

// Official Material 3 Expressive MotionScheme spring tokens (ExpressiveMotionTokens in Material 3 1.9).
@Composable
fun <T> monicaFastSpatialSpec(reduceAnimations: Boolean = LocalReduceAnimations.current): FiniteAnimationSpec<T> =
    if (reduceAnimations) snap() else spring(dampingRatio = 0.6f, stiffness = 800f)

@Composable
fun <T> monicaDefaultSpatialSpec(reduceAnimations: Boolean = LocalReduceAnimations.current): FiniteAnimationSpec<T> =
    if (reduceAnimations) snap() else spring(dampingRatio = 0.8f, stiffness = 380f)

@Composable
fun <T> monicaSlowSpatialSpec(reduceAnimations: Boolean = LocalReduceAnimations.current): FiniteAnimationSpec<T> =
    if (reduceAnimations) snap() else spring(dampingRatio = 0.8f, stiffness = 200f)

@Composable
fun <T> monicaFastEffectsSpec(reduceAnimations: Boolean = LocalReduceAnimations.current): FiniteAnimationSpec<T> =
    if (reduceAnimations) snap() else spring(dampingRatio = 1f, stiffness = 3800f)

@Composable
fun <T> monicaDefaultEffectsSpec(reduceAnimations: Boolean = LocalReduceAnimations.current): FiniteAnimationSpec<T> =
    if (reduceAnimations) snap() else spring(dampingRatio = 1f, stiffness = 1600f)

@Composable
fun MonicaTheme(
    themeMode: VaultThemeMode = VaultThemeMode.SYSTEM,
    selectedColorScheme: VaultColorScheme = VaultColorScheme.DEFAULT,
    customColorSeeds: CustomColorSeeds = CustomColorSeeds(),
    oledPureBlackEnabled: Boolean = false,
    reduceAnimations: Boolean = false,
    content: @Composable () -> Unit,
) {
    val dark = when (themeMode) {
        VaultThemeMode.SYSTEM -> isSystemInDarkTheme()
        VaultThemeMode.LIGHT -> false
        VaultThemeMode.DARK -> true
    }
    val colors = (if (selectedColorScheme == VaultColorScheme.DEFAULT) platformDynamicColorScheme(dark) else null)
        ?: monicaPalette(dark, selectedColorScheme, customColorSeeds)
    platformSystemBarAppearance(dark)
    CompositionLocalProvider(LocalReduceAnimations provides reduceAnimations) {
        MaterialTheme(
            colorScheme = if (dark && oledPureBlackEnabled) colors.withPureBlackSurfaces() else colors,
            shapes = MonicaExpressiveShapes,
            typography = MonicaTypography,
            content = content,
        )
    }
}

private fun androidx.compose.material3.ColorScheme.withPureBlackSurfaces(): androidx.compose.material3.ColorScheme {
    val pureBlack = androidx.compose.ui.graphics.Color(0xFF000000)
    val elevatedBlack = androidx.compose.ui.graphics.Color(0xFF050505)
    val outlineBlack = androidx.compose.ui.graphics.Color(0xFF141414)
    return copy(background = pureBlack, surface = pureBlack, surfaceDim = pureBlack,
        surfaceBright = elevatedBlack, surfaceContainerLowest = pureBlack, surfaceContainerLow = pureBlack,
        surfaceContainer = pureBlack, surfaceContainerHigh = elevatedBlack, surfaceContainerHighest = outlineBlack,
        inverseSurface = androidx.compose.ui.graphics.Color(0xFFF2F2F2), surfaceVariant = outlineBlack,
        outlineVariant = androidx.compose.ui.graphics.Color(0xFF1F1F1F), scrim = pureBlack)
}
