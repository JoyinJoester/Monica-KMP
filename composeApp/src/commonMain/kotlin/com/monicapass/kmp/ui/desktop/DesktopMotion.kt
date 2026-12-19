package com.monicapass.kmp.ui.desktop

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

internal val LocalDesktopMotionEnabled = staticCompositionLocalOf { true }

@Composable
internal fun desktopMotionEnabled(): Boolean {
    return isDesktopUi && com.monicapass.kmp.ui.materialMotionEnabled()
}

/** Transforms only the current content. Never owns an outgoing page or delays its disposal. */
@Composable
internal fun rememberDesktopEntrance(
    routeKey: Any,
    enabled: Boolean = true,
    modal: Boolean = false,
    direction: Int = 0,
): Modifier {
    if (!isDesktopUi) return Modifier
    val motion = desktopMotionEnabled() && enabled
    // Use critically damped springs for full-page / modal entrances so large surfaces glide
    // into place without overshooting past 0px and visually jittering on page switches.
    val spatialSpec = if (modal) {
        spring<Float>(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 520f)
    } else {
        spring<Float>(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = 620f)
    }
    val effectsSpec = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
    var firstComposition by remember { mutableStateOf(true) }
    val shouldAnimate = motion && (modal || !firstComposition)
    val spatialProgress = remember(routeKey) { Animatable(if (shouldAnimate) 0f else 1f) }
    // Navigation intent belongs to this entrance; ordinary recomposition must not reverse it.
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val slideDirection = remember(routeKey) { if (rtl) -direction else direction }
    val effectsProgress = if (!modal && slideDirection != 0) {
        remember(routeKey) { Animatable(if (shouldAnimate) 0f else 1f) }
    } else null
    SideEffect { firstComposition = false }
    LaunchedEffect(spatialProgress, motion) {
        if (motion) spatialProgress.animateTo(1f, spatialSpec)
        else spatialProgress.snapTo(1f)
    }
    if (effectsProgress != null) LaunchedEffect(effectsProgress, motion) {
        if (motion) effectsProgress.animateTo(1f, effectsSpec)
        else effectsProgress.snapTo(1f)
    }
    val slideSign = if (slideDirection < 0) -1f else 1f
    return Modifier.graphicsLayer {
        val spatialRemaining = if (motion) 1f - spatialProgress.value else 0f
        if (modal) {
            translationY = 10.dp.toPx() * spatialRemaining
            scaleX = 1f - .025f * spatialRemaining
            scaleY = scaleX
        } else if (effectsProgress != null) {
            translationX = 10.dp.toPx() * slideSign * spatialRemaining
            alpha = if (motion) (0.76f + 0.24f * effectsProgress.value).coerceIn(0f, 1f) else 1f
        } else {
            translationY = 7.dp.toPx() * spatialRemaining
        }
    }
}

/** Expressive pointer feedback; disabling motion settles immediately, including mid-animation. */
@Composable
internal fun desktopFeedback(target: Float, enabled: Boolean = true): State<Float> {
    if (!enabled || !desktopMotionEnabled()) return rememberUpdatedState(target)
    return animateFloatAsState(
        targetValue = target,
        animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
        label = "DesktopFeedback",
    )
}
